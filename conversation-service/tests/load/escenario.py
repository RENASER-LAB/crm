"""Carga T052/SC-005: 50 conversaciones, 5 entradas por segundo, 10 minutos (por defecto).

Levanta API y worker reales contra un schema efímero (modelo y canal falsos, CRM apagado), envía
webhooks firmados a ritmo constante y mide, por cada entrada, el tiempo hasta que el canal falso
acepta la respuesta de su conversación. El modelo falso no tarda: el resultado mide cola, base y
worker, no al proveedor de IA; la latencia del proveedor real se suma aparte (ver evidencia).

  .venv/bin/python tests/load/escenario.py [--minutos 10] [--por-segundo 5] [--conversaciones 50]
"""

import argparse
import hashlib
import hmac
import json
import random
import statistics
import sys
import threading
import time
from datetime import UTC, datetime
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(RAIZ / "tools"))

from e2e_maestro import SECRETO, Ensayo  # noqa: E402

# Sólo preguntas que el conocimiento aprobado responde: una pregunta no publicada deriva la
# conversación a una persona y el bot deja de responder en ella, lo que no mediría la latencia.
TEXTOS = [
    "¿Cuál es el horario?",
    "Hola, ¿cuál es el horario del evento?",
    "horario por favor",
    "¿A qué hora es? horario",
]


def p(valores, q):
    if not valores:
        return None
    orden = sorted(valores)
    return round(orden[min(len(orden) - 1, int(q * len(orden)))], 3)


class Carga(Ensayo):
    def __init__(self, artifacts, conversaciones):
        super().__init__(artifacts)
        self.telefonos = [f"51988{n:06d}" for n in range(conversaciones)]
        self.enviados = []  # (conversacion telefono, t_envio monotónico, http)
        self.aceptados = {}  # envio_id -> (telefono, t_observado monotónico)
        self.parar = threading.Event()

    def enviar(self, telefono, texto, n):
        value = {
            "metadata": {"phone_number_id": "111"},
            "messages": [
                {
                    "id": f"carga-{n}",
                    "from": telefono,
                    "timestamp": str(int(time.time())),
                    "type": "text",
                    "text": {"body": texto},
                }
            ],
        }
        raw = json.dumps(
            {
                "object": "whatsapp_business_account",
                "entry": [{"changes": [{"field": "messages", "value": value}]}],
            }
        ).encode()
        firma = "sha256=" + hmac.new(SECRETO.encode(), raw, hashlib.sha256).hexdigest()
        t = time.monotonic()
        r = self.client.post("/webhooks/whatsapp", content=raw, headers={"x-hub-signature-256": firma})
        return t, r.status_code, time.monotonic() - t

    def observar(self):
        while not self.parar.wait(0.1):
            with self.store.conexion() as conn:
                filas = conn.execute(
                    """SELECT e.id,i.interlocutor FROM envio e JOIN conversacion c ON c.id=e.conversacion_id
                    JOIN identidad_canal i ON i.id=c.identidad_id WHERE e.estado='ACEPTADO'"""
                ).fetchall()
            ahora = time.monotonic()
            for f in filas:
                self.aceptados.setdefault(f["id"], (f["interlocutor"], ahora))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--minutos", type=float, default=10)
    parser.add_argument("--por-segundo", type=float, default=5)
    parser.add_argument("--conversaciones", type=int, default=50)
    args = parser.parse_args()
    stamp = datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ")
    artifacts = RAIZ / ".e2e-artifacts" / f"carga-{stamp}"
    artifacts.mkdir(parents=True)
    carga = Carga(artifacts, args.conversaciones)
    resumen = {"parametros": vars(args), "modelo": "fake", "canal": "fake", "crm": False}
    try:
        carga.preparar()
        observador = threading.Thread(target=carga.observar, daemon=True)
        observador.start()
        intervalo, total = 1 / args.por_segundo, int(args.minutos * 60 * args.por_segundo)
        inicio = time.monotonic()
        acks = []
        for n in range(total):
            objetivo = inicio + n * intervalo
            espera = objetivo - time.monotonic()
            if espera > 0:
                time.sleep(espera)
            telefono, texto = random.choice(carga.telefonos), random.choice(TEXTOS)
            t, http, ack = carga.enviar(telefono, texto, n)
            carga.enviados.append((telefono, t, http, texto))
            acks.append(ack)
        duracion_envio = time.monotonic() - inicio
        # Margen para drenar la cola antes de medir.
        limite = time.monotonic() + 60
        while time.monotonic() < limite:
            with carga.store.conexion() as conn:
                pendientes = conn.execute(
                    """SELECT (SELECT count(*) FROM envio WHERE estado IN ('PENDIENTE','DESPACHANDO'))
                    + (SELECT count(*) FROM conversacion WHERE atencion='AUTOMATICA'
                       AND procesada_hasta<ultima_entrada_secuencia) AS n"""
                ).fetchone()["n"]
            if pendientes == 0:
                break
            time.sleep(0.5)
        time.sleep(0.3)
        carga.parar.set()
        observador.join(timeout=5)

        # Latencia de cada entrada = primera aceptación observada en su conversación después de enviarla.
        por_telefono = {}
        for telefono, t_obs in carga.aceptados.values():
            por_telefono.setdefault(telefono, []).append(t_obs)
        for lista in por_telefono.values():
            lista.sort()
        latencias, sin_respuesta = [], {}
        for telefono, t, _http, texto in carga.enviados:
            siguiente = next((x for x in por_telefono.get(telefono, []) if x >= t), None)
            if siguiente is None:
                sin_respuesta[texto] = sin_respuesta.get(texto, 0) + 1
            else:
                latencias.append(siguiente - t)
        with carga.store.conexion() as conn:
            conteos = conn.execute(
                """SELECT (SELECT count(*) FROM mensaje WHERE direccion='ENTRANTE') entradas,
                (SELECT count(*) FROM envio) envios,
                (SELECT count(*) FROM envio WHERE estado='ACEPTADO') aceptados,
                (SELECT count(*) FROM envio WHERE estado='INCIERTO') inciertos,
                (SELECT count(*) FROM conversacion) conversaciones"""
            ).fetchone()
            por_atencion = {
                r["atencion"]: r["n"]
                for r in conn.execute("SELECT atencion,count(*) AS n FROM conversacion GROUP BY 1").fetchall()
            }
            motivos = {
                f"{r['estado']}:{r['motivo']}": r["n"]
                for r in conn.execute(
                    "SELECT estado,coalesce(motivo,'-') AS motivo,count(*) AS n FROM envio GROUP BY 1,2"
                ).fetchall()
            }
        resumen.update(
            {
                "entradas_enviadas": len(carga.enviados),
                "http_no_200": sum(1 for _, _, h, _ in carga.enviados if h != 200),
                "ritmo_real_por_s": round(len(carga.enviados) / duracion_envio, 2),
                "ack_webhook_p95_s": p(acks, 0.95),
                "latencia_texto_p50_s": p(latencias, 0.5),
                "latencia_texto_p95_s": p(latencias, 0.95),
                "latencia_texto_max_s": round(max(latencias), 3) if latencias else None,
                "latencia_media_s": round(statistics.mean(latencias), 3) if latencias else None,
                "entradas_sin_respuesta_posterior_por_texto": sin_respuesta,
                "base": dict(conteos),
                "conversaciones_por_atencion": por_atencion,
                "envios_por_motivo": motivos,
                "cumple_p95_texto_8s": bool(latencias) and p(latencias, 0.95) <= 8,
                "nota": "Entradas seguidas de una misma conversación pueden agruparse en un turno;"
                " una entrada sin respuesta posterior es la que quedó cubierta por la respuesta de otra.",
            }
        )
    finally:
        carga.parar.set()
        carga.cerrar()
        (artifacts / "resumen.json").write_text(json.dumps(resumen, indent=2, ensure_ascii=False))
        print(json.dumps(resumen, indent=2, ensure_ascii=False))
    return 0 if resumen.get("cumple_p95_texto_8s") else 1


if __name__ == "__main__":
    sys.exit(main())
