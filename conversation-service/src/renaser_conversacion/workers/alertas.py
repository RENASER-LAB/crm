"""Las alertas del pase sin atender (spec 042, R20): programa, cancela y envía lo vencido.

Solo orquesta: el plan (a quién y cuándo) es `PlanDeAlertas`, los responsables salen de la marca publicada,
el cuarto del equipo es `CuartoDelEquipo` y el envío es el de siempre (`SeguimientoNoResponde.encolar`, la
política común, la cola de envíos y el despachador). Cada alerta se reclama una sola vez por `(pase, nivel)`.
"""

from datetime import datetime, timedelta

from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.conversacion_equipo import CuartoDelEquipo
from renaser_conversacion.dominio.escalamiento import Decision, PlanDeAlertas, programadas
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.pase_motivos import INVITACION_EX, MOTIVOS
from renaser_conversacion.dominio.seguimiento_recorrido import Omitir, SeguimientoNoResponde, primer_nombre
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.pases import AlertasPostgres, PasesPostgres
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto
from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados

ORIGEN = "EQUIPO"
PLANTILLA_PRIMERA = "alerta_pase_humano"
PLANTILLA_SIN_ATENDER = "alerta_pase_sin_atender"
VIGENCIA_PERMISO = timedelta(minutes=30)
LIMITE_DE_PASES = 50
SIN_NOMBRE = "una persona"


class Alertas:
    def __init__(self, almacen, reloj=ahora):
        self.almacen, self.reloj = almacen, reloj
        self.base = SeguimientoNoResponde(almacen, reloj)
        self.alertas = AlertasPostgres()

    def una_vez(self) -> bool:
        """Una vuelta: cancela las de pases atendidos, programa y envía las vencidas. Si hizo algo."""
        modo = self.almacen.settings.alertas_modo
        if modo == "apagado":
            with self.almacen.conexion() as conn:
                return self.alertas.cancelar_las_programadas(conn, "apagado") > 0
        t = self.reloj()
        with self.almacen.conexion() as conn:
            hubo = self.alertas.cancelar_las_de_pases_resueltos(conn) > 0
            hubo = self.alertas.marcar_fallidas(conn) > 0 or hubo
            pases = self.alertas.abiertos(conn, LIMITE_DE_PASES)
        for pase in pases:
            hubo = self._revisar(pase, t, modo) or hubo
        return hubo

    def _revisar(self, pase: dict, t: datetime, modo: str) -> bool:
        """Lo vencido de un pase abierto: lo decide el plan; cada decisión se ejecuta en su transacción."""
        with self.almacen.conexion() as conn:
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (pase["cuenta_id"],)).fetchone()
            marca = ResponsablesPublicados.marca_de(conn, cuenta)
            esc = ResponsablesPublicados.de(marca, cuenta["id"])
            if esc is None or not esc.regla.activo:
                return False
            self.alertas.programar(conn, pase["id"], programadas(pase["abierto_en"], esc.regla))
            filas = self.alertas.de_pase(conn, pase["id"])
            bajas = {r.telefono for r in esc.responsables if suprimida(conn, pase["ambito"], r.telefono)}
        decisiones = PlanDeAlertas.siguientes(
            abierto_en=pase["abierto_en"],
            regla=esc.regla,
            responsables=esc.responsables,
            resueltos={a["nivel"] for a in filas if a["estado"] != "PROGRAMADA"},
            avisados={a["destino"] for a in filas if a["estado"] == "ENVIADA" and a["destino"]},
            bajas=bajas,
            ahora=t,
            zona=esc.zona,
        )
        contexto = {"marca": (marca or {}).get("nombre") or "la marca", "regla": esc.regla, "modo": modo}
        return any([self._resolver(pase, d, t, contexto) for d in decisiones])

    def _resolver(self, pase: dict, decision: Decision, t: datetime, contexto: dict) -> bool:
        with self.almacen.conexion() as conn:
            if decision.omitir_por:
                return self.alertas.reclamar(
                    conn, pase["id"], decision.nivel, "OMITIDA", decision.omitir_por, None, t
                )
            if contexto["modo"] == "falso":
                return self.alertas.reclamar(
                    conn, pase["id"], decision.nivel, "ENVIADA", "canal_falso", decision.responsable, t
                )
            return self._enviar(conn, pase, decision, t, contexto)

    def _enviar(self, conn, pase: dict, decision: Decision, t: datetime, contexto: dict) -> bool:
        r, nivel = decision.responsable, decision.nivel
        # Orden común: sujeto -> cuenta -> conversación (la del responsable, no la de la persona).
        bloquear_sujeto(conn, pase["ambito"], r.telefono)
        cuenta = conn.execute(
            "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (pase["cuenta_id"],)
        ).fetchone()
        vigente = conn.execute("SELECT estado FROM pase_humano WHERE id=%s", (pase["id"],)).fetchone()
        if vigente["estado"] != "ABIERTO":
            return self.alertas.reclamar(conn, pase["id"], nivel, "OMITIDA", "atendido", r, t)
        if not self.alertas.reclamar(conn, pase["id"], nivel, "ENVIADA", None, r, t):
            return False  # otro worker la tomó: no sale dos veces
        sala = CuartoDelEquipo().de(conn, cuenta, r.telefono)
        try:
            armado = self._armar(conn, pase, nivel, r, cuenta, t, contexto)
        except Omitir as o:
            return self._no_salio(conn, pase, nivel, r, str(o), t)
        clave = f"alerta:{pase['id']}:{nivel}"
        salida = self.base.encolar(conn, sala, cuenta, armado, t, origen=ORIGEN, clave=clave)
        if salida.razon:
            return self._no_salio(conn, pase, nivel, r, salida.razon, t)
        self.alertas.anotar_envio(conn, pase["id"], nivel, salida.envio_id)
        auditar(conn, sala, "bot", "alerta:enviar", {"pase": str(pase["id"]), "nivel": nivel})
        return True

    def _no_salio(self, conn, pase, nivel, responsable, motivo: str, t) -> bool:
        conn.execute(
            "UPDATE alerta_pase SET estado='OMITIDA',motivo=%s,enviada_en=NULL WHERE pase_id=%s AND nivel=%s",
            (motivo, pase["id"], nivel),
        )
        return True

    def _armar(self, conn, pase: dict, nivel: int, responsable, cuenta: dict, t: datetime, contexto: dict):
        """(contenido, plantilla local, permiso): siempre una plantilla aprobada; jamás texto libre."""
        nombre = PLANTILLA_PRIMERA if nivel == 1 else PLANTILLA_SIN_ATENDER
        plantilla = conn.execute(
            """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s AND nombre=%s
            AND estado='APROBADA' ORDER BY (idioma='es') DESC, created_at DESC LIMIT 1 FOR SHARE""",
            (pase["ambito"], cuenta["id"], nombre),
        ).fetchone()
        if plantilla is None:
            raise Omitir("plantilla_no_aprobada")
        valores = {
            "1": responsable.nombre,
            "2": contexto["marca"],
            "3": primer_nombre(self._nombre(conn, pase)) or SIN_NOMBRE,
            "4": self._cuarta(pase, nivel, t, contexto["regla"]),
        }
        if set(plantilla["variables"]) != set(valores):
            raise Omitir("variables_plantilla_invalidas")
        contenido = {
            "type": "template",
            "name": plantilla["nombre"],
            "language": plantilla["idioma"],
            "variables": valores,
        }
        permiso = {
            "finalidad": "TRAMITE",
            "valid_until": t + VIGENCIA_PERMISO,
            "evidencia": {
                "texto": "Aviso interno al equipo por una persona que espera atención",
                "version": "alerta-v1",
                "origen": "alerta_pase",
                "pase": str(pase["id"]),
            },
        }
        return contenido, plantilla, permiso

    @staticmethod
    def _nombre(conn, pase: dict) -> str | None:
        """El nombre captado en la conversación; un invitado de EX no lo dijo: el de su invitación."""
        nombre = PasesPostgres.nombre_de(conn, pase["conversacion_id"])
        if not nombre and pase["motivo"] == INVITACION_EX:
            nombre = PasesPostgres.nombre_del_recordatorio(conn, pase["conversacion_id"])
        return nombre

    @staticmethod
    def _cuarta(pase: dict, nivel: int, t: datetime, regla) -> str:
        """La alerta 1 dice el motivo; la 2 y la 3, cuántos minutos lleva esperando."""
        if nivel == 1:
            return MOTIVOS.get(pase["motivo"], MOTIVOS["otro"]).texto
        minimo = regla.minutos_siguiente if nivel == 2 else regla.minutos_jefe
        return str(max(minimo, int((t - pase["abierto_en"]).total_seconds() // 60)))
