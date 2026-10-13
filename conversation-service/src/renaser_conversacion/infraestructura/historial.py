"""Exportación e importación del historial heredado del CRM (T046, FR-027).

El origen es el esquema `crm` del CRM Java (`conversacion` y `mensaje`), leído en una transacción
de sólo lectura. La exportación es un JSONL con una conversación por línea y su hash; un manifiesto
aparte guarda conteos y hash total. La importación crea identidad/conversación/mensajes propios con
IDs UUIDv7 nuevos y conserva los IDs históricos dentro de `contenido.legado`: los IDs del CRM siguen
siendo opacos y no se reescriben.

Reanudable por diseño: cada conversación se importa en su propia transacción y se reconoce por su
ID histórico, así que repetir la importación tras un corte no duplica nada. El historial importado
queda como ya procesado (`procesada_hasta = ultima_entrada_secuencia`): el bot nunca contesta
mensajes viejos. Ni la cadena de conexión ni credenciales se escriben en la exportación.
"""

import json
from collections.abc import Iterator
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any
from uuid import UUID

import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.infraestructura.postgres import Almacen, eliminado_despues

VERSION_FORMATO = 1
# Columnas exportadas: todo lo que describe el mensaje; nada de configuración ni secretos.
CAMPOS_MENSAJE = (
    "id", "direccion", "tipo", "texto", "boton_id", "flow_id", "flow_datos", "plantilla",
    "provider_message_id", "estado", "motivo", "params", "creado_en",
)  # fmt: skip
TIPOS = {"TEXTO": "text", "BOTON": "button", "FLOW": "flow", "PLANTILLA": "template", "IMAGEN": "image"}


def _iso(valor: Any) -> Any:
    return valor.isoformat() if isinstance(valor, datetime) else valor


def _limpio(fila: dict) -> dict:
    return {k: (str(v) if isinstance(v, UUID) else _iso(v)) for k, v in fila.items()}


def hash_conversacion(conversacion: dict, mensajes: list[dict]) -> str:
    return digest({"conversacion": conversacion, "mensajes": mensajes})


@dataclass
class Manifiesto:
    version: int = VERSION_FORMATO
    conversaciones: int = 0
    mensajes: int = 0
    hashes: list[str] = field(default_factory=list)
    ultimo_id: str | None = None

    @property
    def hash_total(self) -> str:
        return digest(self.hashes)

    def guardar(self, ruta: Path):
        datos = {
            "version": self.version,
            "conversaciones": self.conversaciones,
            "mensajes": self.mensajes,
            "hash_total": self.hash_total,
            "hashes": self.hashes,
            "ultimo_id": self.ultimo_id,
            "actualizado": ahora().isoformat(),
        }
        temporal = ruta.with_suffix(".tmp")
        temporal.write_text(json.dumps(datos, indent=2))
        temporal.replace(ruta)

    @classmethod
    def cargar(cls, ruta: Path) -> "Manifiesto":
        if not ruta.exists():
            return cls()
        datos = json.loads(ruta.read_text())
        if datos["version"] != VERSION_FORMATO:
            raise ValueError("Formato de exportación incompatible")
        return cls(
            datos["version"], datos["conversaciones"], datos["mensajes"], datos["hashes"], datos["ultimo_id"]
        )


def _conversaciones_origen(conn, esquema: str, desde: str | None, lote: int) -> Iterator[dict]:
    cursor = desde
    while True:
        filas = conn.execute(
            f"""SELECT id,telefono_normalizado,estado,ventana_expira_en,ultimo_entrante_en,
            creado_en,actualizado_en FROM {esquema}.conversacion
            WHERE %(desde)s::uuid IS NULL OR id > %(desde)s::uuid ORDER BY id LIMIT %(lote)s""",
            {"desde": cursor, "lote": lote},
        ).fetchall()
        if not filas:
            return
        yield from filas
        cursor = str(filas[-1]["id"])


def exportar(origen_url: str, destino: Path, esquema: str = "crm", lote: int = 200) -> Manifiesto:
    """Exporta en orden de ID; si el archivo ya existe, continúa tras el último ID del manifiesto."""
    if not esquema.isidentifier():
        raise ValueError("Esquema inválido")
    manifiesto_ruta = destino.with_suffix(".manifiesto.json")
    manifiesto = Manifiesto.cargar(manifiesto_ruta)
    with psycopg.connect(origen_url, row_factory=dict_row) as conn, destino.open("a") as salida:
        conn.execute("SET TRANSACTION READ ONLY")
        for convo in _conversaciones_origen(conn, esquema, manifiesto.ultimo_id, lote):
            mensajes = [
                _limpio(m)
                for m in conn.execute(
                    f"SELECT {','.join(CAMPOS_MENSAJE)} FROM {esquema}.mensaje "
                    "WHERE conversacion_id=%s ORDER BY creado_en,id",
                    (convo["id"],),
                ).fetchall()
            ]
            conversacion = _limpio(convo)
            huella = hash_conversacion(conversacion, mensajes)
            salida.write(
                json.dumps({"conversacion": conversacion, "mensajes": mensajes, "hash": huella}) + "\n"
            )
            salida.flush()
            manifiesto.conversaciones += 1
            manifiesto.mensajes += len(mensajes)
            manifiesto.hashes.append(huella)
            manifiesto.ultimo_id = conversacion["id"]
            manifiesto.guardar(manifiesto_ruta)
    return manifiesto


@dataclass
class ResultadoImportacion:
    importadas: int = 0
    ya_importadas: int = 0
    mensajes: int = 0
    conflictos: list[dict] = field(default_factory=list)


def _interlocutor(telefono: str) -> str:
    return telefono.removeprefix("+").strip()


def _contenido(m: dict, legado_conversacion: str) -> dict:
    contenido: dict[str, Any] = {"type": TIPOS.get(m["tipo"] or "", "legacy"), "body": m["texto"] or ""}
    for clave in ("boton_id", "flow_id", "plantilla", "motivo"):
        if m.get(clave):
            contenido[clave] = m[clave]
    contenido["legado"] = {
        "id": m["id"],
        "conversacion_id": legado_conversacion,
        "estado": m["estado"],
        "flow_datos": m["flow_datos"],
        "params": m["params"],
    }
    return contenido


def importar_linea(almacen: Almacen, cuenta_id: UUID, linea: dict, resultado: ResultadoImportacion):
    convo, mensajes = linea["conversacion"], linea["mensajes"]
    if hash_conversacion(convo, mensajes) != linea["hash"]:
        resultado.conflictos.append({"legado": convo["id"], "motivo": "hash_alterado"})
        return
    interlocutor = _interlocutor(convo["telefono_normalizado"])
    with almacen.conexion() as conn:
        cuenta = conn.execute(
            "SELECT id,ambito FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta_id,)
        ).fetchone()
        if not cuenta:
            raise ValueError("Cuenta destino inexistente")
        ultimo = max((m["creado_en"] for m in mensajes), default=convo["creado_en"])
        if eliminado_despues(conn, cuenta["ambito"], interlocutor, datetime.fromisoformat(ultimo)):
            # La persona pidió eliminar sus datos después de este historial: no se reimporta.
            resultado.conflictos.append({"legado": convo["id"], "motivo": "sujeto_eliminado"})
            return
        identidad = conn.execute(
            """INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor) VALUES(%s,%s,%s,%s)
            ON CONFLICT(ambito,cuenta_id,interlocutor) DO UPDATE SET interlocutor=EXCLUDED.interlocutor
            RETURNING id""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], interlocutor),
        ).fetchone()
        existente = conn.execute(
            "SELECT * FROM conversacion WHERE ambito=%s AND cuenta_id=%s AND identidad_id=%s FOR UPDATE",
            (cuenta["ambito"], cuenta["id"], identidad["id"]),
        ).fetchone()
        if existente:
            ya = conn.execute(
                """SELECT count(*) AS n FROM mensaje WHERE conversacion_id=%s
                AND contenido->'legado'->>'conversacion_id'=%s""",
                (existente["id"], convo["id"]),
            ).fetchone()["n"]
            if ya == len(mensajes) and (ya > 0 or existente["secuencia"] == 0):
                resultado.ya_importadas += 1
                return
            # La conversación ya tiene tráfico propio o una importación a medias: no se mezcla.
            resultado.conflictos.append({"legado": convo["id"], "motivo": "conversacion_con_historial"})
            return
        conversacion_id = nuevo_id()
        ultima_entrada_seq = 0
        filas = []
        for secuencia, m in enumerate(mensajes, start=1):
            contenido = _contenido(m, convo["id"])
            if m["direccion"] == "ENTRANTE":
                ultima_entrada_seq = secuencia
            filas.append((secuencia, m, contenido))
        conn.execute(
            """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id,secuencia,ultima_entrada,
            ultima_entrada_secuencia,procesada_hasta,created_at)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                conversacion_id, cuenta["ambito"], cuenta["id"], identidad["id"], len(filas),
                convo["ultimo_entrante_en"], ultima_entrada_seq, ultima_entrada_seq, convo["creado_en"],
            ),
        )  # fmt: skip
        for secuencia, m, contenido in filas:
            provider = m["provider_message_id"]
            if m["direccion"] == "ENTRANTE" and provider:
                # El índice de entradas es único por cuenta; un duplicado histórico conserva su texto.
                repetido = conn.execute(
                    """SELECT 1 FROM mensaje WHERE cuenta_id=%s AND provider_message_id=%s
                    AND direccion='ENTRANTE'""",
                    (cuenta["id"], provider),
                ).fetchone()
                if repetido:
                    contenido["legado"]["provider_message_id_repetido"] = provider
                    provider = None
            conn.execute(
                """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,
                provider_message_id,tipo,texto,contenido,payload_hash,occurred_at)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
                (
                    nuevo_id(), cuenta["ambito"], cuenta["id"], conversacion_id, secuencia, m["direccion"],
                    provider, contenido["type"], m["texto"] or "", Jsonb(contenido), digest(m),
                    m["creado_en"],
                ),
            )  # fmt: skip
        conn.execute(
            """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
            VALUES(%s,%s,'migracion','IMPORTAR_HISTORIAL','conversacion',%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                Jsonb(
                    {"conversacion_id": str(conversacion_id), "legado": convo["id"], "hash": linea["hash"]}
                ),
            ),
        )
    resultado.importadas += 1
    resultado.mensajes += len(mensajes)


def importar(almacen: Almacen, cuenta_id: UUID, origen: Path) -> ResultadoImportacion:
    resultado = ResultadoImportacion()
    with origen.open() as entrada:
        for texto in entrada:
            if texto.strip():
                importar_linea(almacen, cuenta_id, json.loads(texto), resultado)
    return resultado


def verificar(almacen: Almacen, cuenta_id: UUID, origen: Path) -> dict:
    """Recalcula el hash de cada conversación importada desde la base y lo compara con la exportación."""
    esperado = Manifiesto.cargar(origen.with_suffix(".manifiesto.json"))
    diferencias, encontrados, mensajes = [], 0, 0
    with origen.open() as entrada, almacen.conexion() as conn:
        for texto in entrada:
            if not texto.strip():
                continue
            linea = json.loads(texto)
            filas = conn.execute(
                """SELECT m.contenido,m.direccion,m.texto,m.payload_hash FROM mensaje m
                WHERE m.cuenta_id=%s AND m.contenido->'legado'->>'conversacion_id'=%s ORDER BY m.secuencia""",
                (cuenta_id, linea["conversacion"]["id"]),
            ).fetchall()
            originales = {m["id"]: m for m in linea["mensajes"]}
            reconstruidos = [originales.get(f["contenido"]["legado"]["id"]) for f in filas]
            fieles = all(
                o is not None
                and f["direccion"] == o["direccion"]
                and f["texto"] == (o["texto"] or "")
                and f["payload_hash"] == digest(o)
                for f, o in zip(filas, reconstruidos, strict=True)
            )
            if len(filas) != len(linea["mensajes"]) or reconstruidos != linea["mensajes"] or not fieles:
                diferencias.append(linea["conversacion"]["id"])
                continue
            encontrados += 1
            mensajes += len(filas)
    return {
        "conversaciones_esperadas": esperado.conversaciones,
        "conversaciones_verificadas": encontrados,
        "mensajes_esperados": esperado.mensajes,
        "mensajes_verificados": mensajes,
        "hash_total": esperado.hash_total,
        "diferencias": diferencias,
        "ok": not diferencias and encontrados == esperado.conversaciones and mensajes == esperado.mensajes,
    }
