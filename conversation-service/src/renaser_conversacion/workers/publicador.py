"""El publicador asistido de grupos (spec 044, G2): entrega, recuerda y avisa. Solo orquesta.

El CRM dice qué publicaciones vencieron; el plan (`PlanDePublicacion`) decide a quién y cuándo; el cuarto
del equipo (042) es la conversación de cada administradora y el envío es el de siempre
(`SeguimientoNoResponde.encolar`: política común, cola y despachador). Cada nivel se reclama una sola vez
por `(publicación, nivel)` y su estado llega al CRM con entrega recuperable.

Con la ventana de 24 h abierta sale el mensaje listo y el botón «Publicado»; con la ventana cerrada, la
plantilla con «Ver mensaje» (nunca texto libre fuera de la ventana).
"""

import asyncio
import logging
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.boton_publicado import MARCAR, VER, agradecimiento, boton_de, reconocer
from renaser_conversacion.dominio.conversacion_equipo import CuartoDelEquipo
from renaser_conversacion.dominio.escalamiento import ReglaDeEscalamiento, Responsable, programadas
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.dominio.proposito import PROPOSITOS
from renaser_conversacion.dominio.publicador_asistido import (
    Administradores,
    DecisionDePublicacion,
    PlanDePublicacion,
    ReglaDePublicacion,
)
from renaser_conversacion.dominio.seguimiento_recorrido import Omitir, SeguimientoNoResponde
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.crm_grupos import PublicacionVencida
from renaser_conversacion.infraestructura.pases import AvisosPublicacionPostgres
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto
from renaser_conversacion.infraestructura.responsables import ZONA_POR_DEFECTO, ResponsablesPublicados
from renaser_conversacion.workers.sincronizacion import Sincronizacion

ORIGEN = "EQUIPO"
PROPOSITO = "PUBLICACION_GRUPO"
assert PROPOSITO in PROPOSITOS
PLANTILLA_AVISO = "grupo_publicar_aviso"
PLANTILLA_RECORDATORIO = "grupo_publicar_recordatorio"
PLANTILLA_SIN_MARCAR = "grupo_publicar_sin_marcar"
PLANTILLAS = {1: PLANTILLA_AVISO, 2: PLANTILLA_RECORDATORIO, 3: PLANTILLA_SIN_MARCAR}
VIGENCIA_PERMISO = timedelta(minutes=30)
PLAZO_DE_RECLAMO = timedelta(minutes=1)
VENTANA_DE_RESPUESTAS = timedelta(hours=6)  # cuánto atrás se leen los botones y palabras del equipo
SIN_NOMBRE = "equipo"
ESTADO_DEL_NIVEL = {1: "ENTREGADA", 2: "RECORDADA", 3: "AVISADA_JEFE"}
MAX_ESTADOS_POR_VUELTA = 20
ID_VER, ID_PUBLICADO = "gpub:ver:", "gpub:ok:"
BOTON_PUBLICADO, BOTON_YA_LO_PUBLIQUE = "Publicado", "Ya lo publiqué"
PIDE_PUBLICAR = "Cuando lo publiques en el grupo {grupo}, toca el botón."
RECUERDA = (
    "Hola {nombre}, todavía no marcaste como publicado el mensaje del grupo {grupo}. "
    "Si ya lo publicaste, toca el botón."
)
AVISA_AL_JEFE = (
    "{nombre}, en el grupo {grupo} no se marcó como publicado el mensaje de las {hora}. "
    "Revisa con {administradora} cuando puedas."
)
logger = logging.getLogger("renaser.publicador")


def contenidos_libres(
    pub: PublicacionVencida, nivel: int, r: Responsable, hora: str, admin: str
) -> list[dict]:
    """Lo que sale con la ventana abierta, en orden: el mensaje listo y «Publicado» (1); el recordatorio (2);
    el aviso al jefe (3). El archivo va por el enlace firmado y el audio no lleva pie."""
    if nivel == 1:
        if pub.tipo == "TEXTO":
            pieza = {"type": "text", "body": pub.texto}
        elif not pub.enlace_archivo:
            raise Omitir("sin_archivo")
        elif pub.tipo == "IMAGEN":
            pieza = {"type": "media", "kind": "image", "link": pub.enlace_archivo, "caption": pub.texto}
        else:
            pieza = {"type": "media", "kind": "audio", "link": pub.enlace_archivo}
        return [pieza, _boton(_pide_publicar(pub), ID_PUBLICADO, pub.id, BOTON_PUBLICADO)]
    if nivel == 2:
        cuerpo = RECUERDA.format(nombre=r.nombre, grupo=pub.grupo)
        return [_boton(cuerpo, ID_PUBLICADO, pub.id, BOTON_YA_LO_PUBLIQUE)]
    cuerpo = AVISA_AL_JEFE.format(nombre=r.nombre, grupo=pub.grupo, hora=hora, administradora=admin)
    return [{"type": "text", "body": cuerpo}]


def _pide_publicar(pub: PublicacionVencida) -> str:
    return PIDE_PUBLICAR.format(grupo=pub.grupo)


def _boton(cuerpo: str, prefijo: str, publicacion_id: str, titulo: str) -> dict:
    return {
        "type": "interactive",
        "body": cuerpo[:1024],
        "buttons": [{"id": f"{prefijo}{publicacion_id}", "title": titulo}],
    }


def variables_de_plantilla(
    pub: PublicacionVencida, nivel: int, r: Responsable, hora: str, admin: str
) -> dict:
    if nivel == 3:
        return {"1": r.nombre, "2": pub.grupo, "3": hora, "4": admin}
    return {"1": r.nombre, "2": pub.grupo}


def botones_de_plantilla(pub: PublicacionVencida, nivel: int) -> list[str] | None:
    return {1: [f"{ID_VER}{pub.id}"], 2: [f"{ID_PUBLICADO}{pub.id}"]}.get(nivel)


class Publicador:
    def __init__(self, almacen, crm, reloj=ahora):
        self.almacen, self.crm, self.reloj = almacen, crm, reloj
        self.base = SeguimientoNoResponde(almacen, reloj)
        self.avisos = AvisosPublicacionPostgres()

    async def una_vez(self) -> bool:
        """Una vuelta: lo vencido se entrega y los estados pendientes llegan al CRM. Si hizo algo."""
        modo = self.almacen.settings.publicador_modo
        if modo == "apagado" or self.crm is None:
            return False
        t = self.reloj()
        hubo = False
        try:
            vencidas = await self.crm.vencidas(t)
        except ErrorDominio as error:
            logger.warning("publicador: el CRM no entregó lo vencido (%s)", error.code)
            vencidas = []
        for pub in vencidas:
            hubo = await asyncio.to_thread(self._revisar, pub, t, modo) or hubo
        hubo = await asyncio.to_thread(self._atender_respuestas, t, {p.id: p for p in vencidas}) or hubo
        for _ in range(MAX_ESTADOS_POR_VUELTA):
            if not await self._informar_un_estado(t):
                break
            hubo = True
        return hubo

    # ---- lo vencido
    def _revisar(self, pub: PublicacionVencida, t: datetime, modo: str) -> bool:
        with self.almacen.conexion() as conn:
            cuenta = self._cuenta(conn, pub)
            if cuenta is None:
                return False
            marca = ResponsablesPublicados.marca_de(conn, cuenta)
            esc = ResponsablesPublicados.de(marca, cuenta["id"])
            equipo = esc.responsables if esc else []
            zona = esc.zona if esc else ZoneInfo(ZONA_POR_DEFECTO)
            regla = ReglaDePublicacion(True, pub.minutos_recordatorio, pub.minutos_jefe)
            cuando = ReglaDeEscalamiento(True, regla.minutos_recordatorio, regla.minutos_jefe)
            self.avisos.programar(conn, pub.id, programadas(pub.programada_para, cuando))
            admins = Administradores(
                _como_responsable(pub.administradora), _como_responsable(pub.segundo_administrador)
            )
            conocidos = [r for r in (admins.administradora, admins.segundo, *equipo) if r]
            bajas = {r.telefono for r in conocidos if suprimida(conn, cuenta["ambito"], r.telefono)}
            resueltos = self.avisos.resueltos(conn, pub.id)
            marcada = self.avisos.marcada(conn, pub.id)
        decisiones = PlanDePublicacion.siguientes(
            vence=pub.programada_para,
            regla=regla,
            administradores=admins,
            equipo=equipo,
            resueltos=resueltos,
            bajas=bajas,
            marcada=marcada,
            ahora=t,
            zona=zona,
        )
        return any([self._resolver(pub, d, t, modo, cuenta, zona, admins) for d in decisiones])

    @staticmethod
    def _cuenta(conn, pub: PublicacionVencida) -> dict | None:
        if pub.cuenta_id:
            return conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (pub.cuenta_id,)).fetchone()
        return conn.execute(
            """SELECT * FROM cuenta_canal WHERE proveedor='whatsapp'
            ORDER BY principal DESC, created_at LIMIT 1"""
        ).fetchone()

    def _resolver(self, pub, decision: DecisionDePublicacion, t, modo, cuenta, zona, admins) -> bool:
        with self.almacen.conexion() as conn:
            if decision.fallar_por:
                if not self.avisos.reclamar(
                    conn, pub.id, decision.nivel, "FALLIDA", decision.fallar_por, None, t
                ):
                    return False
                self.avisos.estado_por_informar(conn, pub.id, "FALLIDA", t)
                return True
            if decision.omitir_por:
                return self.avisos.reclamar(
                    conn, pub.id, decision.nivel, "OMITIDA", decision.omitir_por, None, t
                )
            destino = ",".join(r.telefono for r in decision.destinatarios)
            if modo == "falso":
                return self._anotar_enviada(conn, pub, decision.nivel, "canal_falso", destino, t)
            return self._enviar(conn, pub, decision, t, cuenta, zona, admins, destino)

    def _anotar_enviada(self, conn, pub, nivel: int, motivo: str | None, destino: str, t) -> bool:
        if not self.avisos.reclamar(conn, pub.id, nivel, "ENVIADA", motivo, destino, t):
            return False
        self.avisos.estado_por_informar(conn, pub.id, ESTADO_DEL_NIVEL[nivel], t)
        return True

    def _enviar(self, conn, pub, decision, t, cuenta, zona, admins, destino) -> bool:
        nivel = decision.nivel
        if not self.avisos.reclamar(conn, pub.id, nivel, "ENVIADA", None, destino, t):
            return False  # otro worker la tomó: no sale dos veces
        hora = pub.programada_para.astimezone(zona).strftime("%H:%M")
        admin = admins.administradora.nombre if admins.administradora else "la administradora"
        salieron, motivo = 0, "sin_destino"
        for r in decision.destinatarios:
            bloquear_sujeto(conn, cuenta["ambito"], r.telefono)
            try:
                if self._entregar(conn, pub, nivel, r, cuenta, t, hora, admin):
                    salieron += 1
            except Omitir as o:
                motivo = str(o)
        if not salieron:
            self.avisos.corregir(conn, pub.id, nivel, "OMITIDA", motivo)
            return True
        self.avisos.estado_por_informar(conn, pub.id, ESTADO_DEL_NIVEL[nivel], t)
        return True

    def _entregar(
        self, conn, pub, nivel: int, r: Responsable, cuenta, t, hora: str, admin: str, base: str | None = None
    ) -> bool:
        """Un destinatario: libre con la ventana abierta; si no, la plantilla. True si salió."""
        libres = contenidos_libres(pub, nivel, r, hora, admin)
        permiso = self._permiso(pub, t)
        base = base or f"gpub:{pub.id}:{nivel}:{r.telefono}"
        for i, contenido in enumerate(libres):
            sala = CuartoDelEquipo().de(conn, cuenta, r.telefono)  # se relee: cada envío avanza la secuencia
            clave = f"{base}:{i}"
            salida = self.base.encolar(
                conn, sala, cuenta, (contenido, None, permiso), t,
                origen=ORIGEN, clave=clave, proposito=PROPOSITO, proposito_ref=pub.id,
            )  # fmt: skip
            if salida.razon == "ventana_cerrada" and i == 0:
                return self._por_plantilla(conn, pub, nivel, r, cuenta, t, hora, admin, sala)
            if salida.razon:
                raise Omitir(salida.razon)
            self.avisos.anotar_envio(conn, pub.id, nivel, salida.envio_id)
        auditar(conn, sala, "bot", "publicador:enviar", {"publicacion": pub.id, "nivel": nivel})
        return True

    def _por_plantilla(self, conn, pub, nivel, r, cuenta, t, hora, admin, sala) -> bool:
        plantilla = conn.execute(
            """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s AND nombre=%s
            AND estado='APROBADA' ORDER BY (idioma='es') DESC, created_at DESC LIMIT 1 FOR SHARE""",
            (cuenta["ambito"], cuenta["id"], PLANTILLAS[nivel]),
        ).fetchone()
        if plantilla is None:
            raise Omitir("plantilla_no_aprobada")
        valores = variables_de_plantilla(pub, nivel, r, hora, admin)
        if set(plantilla["variables"]) != set(valores):
            raise Omitir("variables_plantilla_invalidas")
        contenido = {
            "type": "template",
            "name": plantilla["nombre"],
            "language": plantilla["idioma"],
            "variables": valores,
        }
        if botones := botones_de_plantilla(pub, nivel):
            contenido["quick_replies"] = botones
        salida = self.base.encolar(
            conn, sala, cuenta, (contenido, plantilla, self._permiso(pub, t)), t,
            origen=ORIGEN, clave=f"gpub:{pub.id}:{nivel}:{r.telefono}:plantilla",
            proposito=PROPOSITO, proposito_ref=pub.id,
        )  # fmt: skip
        if salida.razon:
            raise Omitir(salida.razon)
        self.avisos.anotar_envio(conn, pub.id, nivel, salida.envio_id)
        return True

    @staticmethod
    def _permiso(pub, t) -> dict:
        return Publicador._permiso_de(pub.id, t)

    @staticmethod
    def _permiso_de(publicacion_id: str, t) -> dict:
        return {
            "finalidad": "TRAMITE",
            "valid_until": t + VIGENCIA_PERMISO,
            "evidencia": {
                "texto": "Aviso interno a la administradora de un grupo para publicar su mensaje",
                "version": "publicador-v1",
                "origen": "publicador_grupo",
                "publicacion": publicacion_id,
            },
        }

    # ---- lo que contesta el equipo: «Publicado», «Ver mensaje» o la palabra
    def _atender_respuestas(self, t: datetime, vencidas: dict) -> bool:
        with self.almacen.conexion() as conn:
            mensajes = self.avisos.respuestas_del_equipo(conn, t - VENTANA_DE_RESPUESTAS)
        return any([self._atender(m, t, vencidas) for m in mensajes])

    def _atender(self, m: dict, t: datetime, vencidas: dict) -> bool:
        orden = reconocer(boton=boton_de(m["contenido"]), texto=m["texto"] or "", pedido_ref=m["pedido_ref"])
        if orden is None:
            return False
        telefono, pub = m["interlocutor"], vencidas.get(orden.publicacion_id)
        with self.almacen.conexion() as conn:
            # Solo quien recibió el aviso lo puede marcar o pedir; un `gpub:` ajeno no cuenta.
            if not self.avisos.es_destinatario(conn, orden.publicacion_id, telefono):
                return False
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (m["cuenta_id"],)).fetchone()
            bloquear_sujeto(conn, cuenta["ambito"], telefono)
            nombre = _nombre_de(pub, telefono)
            if orden.accion == MARCAR:
                return self._marcar(conn, orden.publicacion_id, telefono, nombre, cuenta, t)
            assert orden.accion == VER
            return pub is not None and self._ver(conn, pub, telefono, nombre, cuenta, m["id"], t)

    def _marcar(self, conn, publicacion_id: str, telefono: str, nombre: str, cuenta, t) -> bool:
        if not self.avisos.estado_por_informar(conn, publicacion_id, "PUBLICADA", t):
            return False  # ya estaba marcada: ni otro estado ni otro «gracias»
        self.avisos.omitir_los_que_faltan(conn, publicacion_id, "publicada")
        sala = CuartoDelEquipo().de(conn, cuenta, telefono)
        gracias = (
            {"type": "text", "body": agradecimiento(nombre, telefono)},
            None,
            self._permiso_de(publicacion_id, t),
        )
        self.base.encolar(
            conn, sala, cuenta, gracias, t, origen=ORIGEN, clave=f"gpub:{publicacion_id}:gracias:{telefono}"
        )
        return True

    def _ver(self, conn, pub, telefono: str, nombre: str, cuenta, mensaje_id, t) -> bool:
        base = f"gpub:{pub.id}:ver:{mensaje_id}"
        if conn.execute(
            "SELECT 1 FROM envio WHERE ambito=%s AND idempotency_key=%s", (cuenta["ambito"], f"{base}:0")
        ).fetchone():
            return False  # ya se le entregó por este toque
        try:
            return self._entregar(conn, pub, 1, Responsable(nombre, telefono), cuenta, t, "", nombre, base)
        except Omitir:
            return False

    # ---- el estado hacia el CRM
    async def _informar_un_estado(self, t: datetime) -> bool:
        fila = await asyncio.to_thread(self._reclamar_estado, t)
        if fila is None:
            return False
        entrega, siguiente = "ENVIADA", None
        try:
            await self.crm.informar_estado(
                fila["publicacion_id"], fila["estado"], fila["ocurrio_en"], f"gpub-estado:{fila['id']}"
            )
        except ErrorDominio as error:
            logger.warning("publicador: el CRM respondió %s al informar un estado", error.code)
            if error.retryable:
                entrega = None
                siguiente = t + timedelta(seconds=Sincronizacion._demora(fila["intentos"] + 1))
            else:
                entrega = "RECHAZADA"
        await asyncio.to_thread(self._cerrar_estado, fila, entrega, siguiente)
        return True

    def _reclamar_estado(self, t):
        with self.almacen.conexion() as conn:
            return self.avisos.reclamar_estado(conn, t, PLAZO_DE_RECLAMO)

    def _cerrar_estado(self, fila, entrega, siguiente) -> None:
        with self.almacen.conexion() as conn:
            self.avisos.cerrar_estado(conn, fila, entrega, siguiente)


def _nombre_de(pub, telefono: str) -> str:
    """El nombre con que la administradora figura en la publicación; sin ella, «equipo»."""
    for persona in (pub.administradora, pub.segundo_administrador) if pub else ():
        if persona and persona.telefono == telefono:
            return persona.nombre
    return SIN_NOMBRE


def _como_responsable(persona) -> Responsable | None:
    return Responsable(persona.nombre, persona.telefono, "ADMINISTRADORA") if persona else None
