"""Procesador de eventos guardados (`portero_evento` PENDIENTE): comentarios por las reglas, lo demás al bot.

- COMENTARIO: se resuelve con el motor de reglas (`flujo.planificar`). Cada regla evaluada deja una
  interacción con su motivo (el «Registro» de la consola); la ganadora ejecuta sus efectos: respuesta pública
  (cola del portero), respuesta privada (se entrega al bot como DISPARO: el bot es el único emisor desde ahí),
  etiqueta y contacto de red (sobre al CRM).
- MENSAJE (DM, mención o respuesta a historia): primero pasa por las reglas de DM (`PALABRA_EN_DM`,
  `CUALQUIER_DM`, `MENCION_EN_HISTORIA`, `RESPUESTA_A_HISTORIA`, `PALABRA_DE_DERIVACION`...), igual que en el
  simulador: una regla ganadora que envía un DM abre la conversación con un DISPARO sin comentario; una que
  deriva pasa la conversación a una persona. Sin regla ganadora manda el PROPÓSITO de la cuenta (spec 016):
  `NINGUNO` (por defecto) no llama al bot y deja el mensaje en el Registro; `EVENTO` lo entrega con la
  campaña de la cuenta; `SOLO_ENLACE` manda un texto fijo con el botón a WhatsApp; `HUMANO` lo pasa a una
  persona. La «baja» siempre va al bot, sea cual sea el propósito.
- BOTON / LEIDO: se entregan al bot tal cual, en orden por persona.
- Cuenta pausada o por reconectar: no contesta nada y lo deja dicho (el interruptor por cuenta).

Todo el trabajo de un evento va en UNA transacción: si el bot no responde, se deshace y el evento sigue
PENDIENTE (la entrega al bot es idempotente por `evento_id`, así que repetirla no duplica).
"""

from __future__ import annotations

import hashlib
import json
import logging
from collections.abc import Callable
from datetime import UTC, date, datetime, timedelta
from uuid import uuid4

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.dominio.politica import es_baja
from renaser_conversacion.dominio.vinculo_red import emitir_token
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import datos, flujo
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.canales.puerto import EventoEntrante, TipoEvento
from renaser_conversacion.portero.canales.serial import evento_de_dict
from renaser_conversacion.portero.dominio import embudo, proposito, vinculo
from renaser_conversacion.portero.dominio.reglas import Estado
from renaser_conversacion.portero.dominio.tipos import Efecto
from renaser_conversacion.portero.workers import envios, sobre
from renaser_conversacion.portero.workers.bot import ClienteBot
from renaser_conversacion.portero.workers.latido import Latidos
from renaser_conversacion.portero.workers.propositos import ESTRATEGIAS

log = logging.getLogger(__name__)
REINTENTABLES = {401, 403, 408, 425, 429}  # + todo 5xx y la falta de respuesta
MOTIVO_PAUSADA = "La cuenta está pausada: el interruptor está apagado"
MOTIVO_RECONEXION = "La cuenta necesita reconectarse: no se contesta hasta entonces"
MAX_TEXTO_INTERACCION = 500
# Lo que una regla abrió se sigue atendiendo mientras Instagram deja contestar.
CONTINUACION = timedelta(hours=24)


def _error_corto(exc: Exception) -> str:
    """Qué queda en `portero_evento.error`: el tipo y, solo de nuestras excepciones, el motivo. El mensaje
    de una excepción de la base o de la red puede traer datos de la persona: no se guarda."""
    if isinstance(exc, ValueError | BotNoResponde):
        return f"{type(exc).__name__}: {exc}"[:300]
    return type(exc).__name__


class BotNoResponde(Exception):
    """El bot no aceptó el evento por ahora: se deshace y se reintenta en la próxima pasada."""


def crudo_hash(ev: EventoEntrante, payload: dict) -> str:
    return hashlib.sha256(json.dumps(payload, sort_keys=True, default=str).encode()).hexdigest()


def evento_para_bot(
    ev: EventoEntrante, payload: dict, campana_codigo: str | None = None, proposito: dict | None = None
) -> dict:
    """El evento normalizado como lo espera `POST /v1/redes/eventos` (nunca el nombre real, solo el id).

    `campana_codigo` es la campaña de la cuenta (propósito `EVENTO`) o de la regla que abrió la
    conversación: el bot la registra como atribución (como si la persona hubiera escrito `(c:código)`) y
    limita a ella lo que ofrece."""
    base = {
        "evento_id": ev.evento_id,
        "red": ev.red.upper(),
        "cuenta_externa": ev.cuenta_externa,
        "ocurrio_en": ev.ocurrio_en.isoformat(),
        "persona": {
            "id_externo": ev.persona.id_externo,
            **({"usuario": ev.persona.usuario[:64]} if ev.persona.usuario else {}),
        },
        "crudo_hash": crudo_hash(ev, payload),
        "tipo": ev.tipo.value,
    }
    if ev.tipo == TipoEvento.MENSAJE:
        base |= {
            "mensaje_id": ev.mensaje_id or ev.id_proveedor,
            "texto": ev.texto,
            "adjuntos": [{"tipo": str(a.get("tipo", "desconocido"))[:32]} for a in ev.adjuntos],
            "respuesta_a_historia": ev.respuesta_a_historia,
            "mencion_historia": ev.mencion_historia,
            "ref": ev.ref,
            "campana_codigo": campana_codigo,
            "proposito": proposito,
        }
    elif ev.tipo == TipoEvento.BOTON:
        base |= {"payload": ev.payload, "mid": ev.mensaje_id, "campana_codigo": campana_codigo}
    elif ev.tipo == TipoEvento.LEIDO:
        base |= {"marca": ev.marca}
    return {k: v for k, v in base.items() if v is not None}


class Procesador:
    def __init__(
        self,
        almacen: Almacen,
        bot: ClienteBot,
        ajustes: AjustesPortero | None = None,
        latidos: Latidos | None = None,
        reloj: Callable[[], datetime] | None = None,
        numero_whatsapp: str = "",
        perfiles=None,
    ) -> None:
        self.almacen, self.bot = almacen, bot
        # `Perfiles` (opcional): el nombre público de quien escribe, para la Bandeja. Sin él, no se pide nada.
        self.perfiles = perfiles
        self._cuenta_en_curso: dict | None = None
        self.aj = ajustes or AjustesPortero()
        self.latidos = latidos or Latidos()
        self.reloj = reloj or (lambda: datetime.now(UTC))
        self.numero = numero_whatsapp
        self._tocadas: list = []  # interacciones creadas en el evento en curso: se resumen al CRM al final

    def pasar(self, limite: int = 100) -> int:
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT e.id, e.cuenta_id, e.payload FROM portero_evento e
                WHERE e.estado='PENDIENTE' ORDER BY e.recibido_en, e.id LIMIT %s""",
                (limite,),
            ).fetchall()
        hechos = 0
        bloqueadas: set[tuple] = set()  # personas con un evento que el bot no aceptó: se conserva su orden
        for f in filas:
            ev = evento_de_dict(f["payload"])
            clave_persona = (str(f["cuenta_id"]), ev.persona.id_externo if ev.persona else "")
            if clave_persona in bloqueadas:
                continue
            try:
                self._procesar(f, ev)
                hechos += 1
            except BotNoResponde:
                bloqueadas.add(clave_persona)
            except Exception as exc:
                log.error("evento %s falló: %s", f["id"], type(exc).__name__)
                with self.almacen.conexion() as conn:
                    conn.execute(
                        "UPDATE portero_evento SET estado='FALLIDO', error=%s WHERE id=%s",
                        (_error_corto(exc), f["id"]),
                    )
        self.latidos.late("eventos")
        return hechos

    # --- un evento ---
    def _procesar(self, f: dict, ev: EventoEntrante) -> None:
        self._tocadas = []
        with self.almacen.conexion() as conn:
            cuenta = datos.cuenta_por_id(conn, f["cuenta_id"])
            self._cuenta_en_curso = cuenta
            nota = None
            if cuenta["estado"] in ("PAUSADA", "REQUIERE_RECONEXION"):
                nota = MOTIVO_PAUSADA if cuenta["estado"] == "PAUSADA" else MOTIVO_RECONEXION
                if ev.tipo == TipoEvento.COMENTARIO:
                    self._interaccion_sin_regla(conn, cuenta, ev, nota)
            elif ev.tipo == TipoEvento.COMENTARIO:
                self._comentario(conn, cuenta, ev)
            elif ev.tipo == TipoEvento.MENSAJE:
                self._mensaje(conn, cuenta, ev, f["payload"])
            elif ev.tipo == TipoEvento.BOTON:
                # Un botón sigue la conversación que ya existe; con propósito EVENTO lleva la campaña de la
                # cuenta.
                de_cuenta = proposito.flujo_de_cuenta(proposito.cuenta_de_fila(cuenta))
                campana = de_cuenta.campana if de_cuenta.tipo == proposito.EVENTO else None
                self.al_bot(ev, f["payload"], campana_codigo=campana)
            elif ev.tipo == TipoEvento.LEIDO:
                self.al_bot(ev, f["payload"])
            sobre.resumenes(conn, self._tocadas)
            conn.execute(
                "UPDATE portero_evento SET estado='PROCESADO', error=%s WHERE id=%s", (nota, f["id"])
            )

    def al_bot(
        self,
        ev: EventoEntrante,
        payload: dict,
        derivar: bool = False,
        campana_codigo: str | None = None,
        proposito: dict | None = None,
    ) -> None:
        cuerpo = evento_para_bot(ev, payload, campana_codigo, proposito)
        if self.perfiles and ev.tipo == TipoEvento.MENSAJE and ev.persona and self._cuenta_en_curso:
            # El webhook no trae el nombre: se le pregunta a Meta (con caché de un mes) y viaja al bot.
            nombre = self.perfiles.nombre(self._cuenta_en_curso, ev.persona.id_externo)
            if nombre:
                cuerpo["persona"]["nombre"] = nombre
        if derivar:
            cuerpo["derivar_humano"] = True
        self._entregar(cuerpo, ev.evento_id)

    def _entregar(self, cuerpo: dict, clave: str) -> None:
        codigo = self.bot.entregar(cuerpo, clave)
        if codigo is not None and 200 <= codigo < 300:
            return
        if codigo is None or codigo in REINTENTABLES or codigo >= 500:
            raise BotNoResponde(f"El bot respondió {codigo}")
        raise ValueError(f"El bot rechazó el evento ({codigo})")  # 4xx definitivo: queda FALLIDO

    # --- comentarios ---
    def _interaccion_sin_regla(self, conn, cuenta: dict, ev: EventoEntrante, motivo: str) -> None:
        fila = conn.execute(
            """INSERT INTO portero_interaccion(id, cuenta_id, regla_id, persona_externa, tipo, id_externo,
            publicacion_externa, texto, resultado, motivo, usuario)
            VALUES (%s,%s,NULL,%s,'COMENTARIO',%s,%s,%s,'IGNORADO',%s,%s)
            ON CONFLICT DO NOTHING RETURNING id""",
            (
                nuevo_id(),
                cuenta["id"],
                ev.persona.id_externo,
                ev.comentario_id,
                ev.publicacion,
                (ev.texto or "")[:MAX_TEXTO_INTERACCION],
                motivo,
                (ev.persona.usuario or None) and ev.persona.usuario[:64],
            ),
        ).fetchone()
        if fila:
            self._tocadas.append(fila["id"])

    def interaccion_de_mensaje(
        self,
        conn,
        cuenta: dict,
        ev: EventoEntrante,
        tipo: str,
        motivo: str,
        *,
        resultado: str = "IGNORADO",
        pierna_privada: str = "NA",
        campana: str | None = None,
    ) -> None:
        """Deja en el Registro lo que pasó con un mensaje que NINGUNA regla atendió (spec 016): sin regla,
        con el porqué en llano. Es lo que ve el equipo cuando una cuenta no contesta."""
        fila = conn.execute(
            """INSERT INTO portero_interaccion(id, cuenta_id, regla_id, persona_externa, tipo, id_externo,
            publicacion_externa, texto, resultado, motivo, pierna_privada, usuario, campana_codigo)
            VALUES (%s,%s,NULL,%s,%s,%s,NULL,%s,%s,%s,%s,%s,%s) RETURNING id""",
            (
                nuevo_id(),
                cuenta["id"],
                ev.persona.id_externo,
                tipo,
                ev.mensaje_id or ev.id_proveedor,
                (ev.texto or "")[:MAX_TEXTO_INTERACCION],
                resultado,
                motivo[:300],
                pierna_privada,
                (ev.persona.usuario or None) and ev.persona.usuario[:64],
                campana,
            ),
        ).fetchone()
        self._tocadas.append(fila["id"])

    def _estado(
        self, conn, cuenta_id, persona: str, comentario_id: str | None, ahora: datetime
    ) -> tuple[Estado, frozenset[str]]:
        privadas = {
            r["id_externo"]
            for r in conn.execute(
                """SELECT id_externo FROM portero_interaccion WHERE cuenta_id=%s AND id_externo=%s
                AND pierna_privada NOT IN ('NA','SALTADA')""",
                (cuenta_id, comentario_id),
            )
        }
        publicas = {
            (r["persona_externa"], r["publicacion_externa"] or "")
            for r in conn.execute(
                """SELECT persona_externa, publicacion_externa FROM portero_interaccion
                WHERE cuenta_id=%s AND persona_externa=%s AND pierna_publica IN ('PENDIENTE','ENVIADA')
                AND creado_en > %s""",
                (cuenta_id, persona, ahora - timedelta(hours=1)),
            )
        }
        conteo = {
            str(r["regla_id"]): r["n"]
            for r in conn.execute(
                """SELECT regla_id, count(*) AS n FROM portero_interaccion
                WHERE cuenta_id=%s AND resultado='COINCIDIO' AND creado_en > %s AND regla_id IS NOT NULL
                GROUP BY regla_id""",
                (cuenta_id, ahora - timedelta(hours=1)),
            )
        }
        # «Ya la recibió» se cuenta con la campaña EFECTIVA con que se atendió (la heredada de la cuenta
        # incluida); las filas anteriores a la spec 016 no la guardaron y caen en la de su regla.
        ya = frozenset(
            r["campana"]
            for r in conn.execute(
                """SELECT DISTINCT COALESCE(i.campana_codigo, g.campana_codigo) AS campana
                FROM portero_interaccion i LEFT JOIN portero_regla g ON g.id = i.regla_id
                WHERE i.cuenta_id=%s AND i.persona_externa=%s AND i.resultado='COINCIDIO'
                AND i.pierna_privada IN ('PENDIENTE','ENVIADA','INCIERTA')
                AND COALESCE(i.campana_codigo, g.campana_codigo) IS NOT NULL""",
                (cuenta_id, persona),
            )
        )
        return Estado(frozenset(privadas), frozenset(publicas), conteo), ya

    def _reglas(self, conn, cuenta: dict) -> list:
        """Las reglas de la cuenta, cada una con su campaña EFECTIVA aquí (spec 016): «la de la cuenta» se
        resuelve con el propósito de ESTA cuenta, así una regla para todas ofrece en cada una lo suyo."""
        filas = conn.execute(
            "SELECT * FROM portero_regla WHERE activa AND (cuenta_id=%s OR cuenta_id IS NULL)",
            (cuenta["id"],),
        ).fetchall()
        return proposito.reglas_con_campana_efectiva(
            [flujo.regla_de_fila(r) for r in filas], proposito.cuenta_de_fila(cuenta)
        )

    def _interacciones(
        self,
        conn,
        cuenta: dict,
        ev: EventoEntrante,
        plan: flujo.Plan,
        tipo: str,
        id_ext: str,
        reglas: list | None = None,
    ):
        """Una fila por regla evaluada, con su porqué (el «Registro»). Devuelve {regla_id: id|None}."""
        nuevas = {}
        campana_de = {r.id: r.campana_codigo for r in reglas or ()}
        for d in plan.resolucion.visibles():
            fila = conn.execute(
                """INSERT INTO portero_interaccion(id, cuenta_id, regla_id, persona_externa, tipo, id_externo,
                publicacion_externa, texto, resultado, motivo, pierna_publica, pierna_privada, usuario,
                campana_codigo)
                VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT (cuenta_id, id_externo, regla_id) DO NOTHING RETURNING id""",
                (
                    nuevo_id(),
                    cuenta["id"],
                    d.regla_id,
                    ev.persona.id_externo,
                    tipo,
                    id_ext,
                    ev.publicacion,
                    (ev.texto or "")[:MAX_TEXTO_INTERACCION],
                    d.resultado,
                    d.motivo[:300],
                    d.pierna_publica,
                    d.pierna_privada,
                    ev.persona.usuario[:64] if ev.persona.usuario else None,
                    campana_de.get(d.regla_id),
                ),
            ).fetchone()
            nuevas[d.regla_id] = fila["id"] if fila else None
            if fila:
                self._tocadas.append(fila["id"])
        return nuevas

    # --- mensajes directos, menciones y respuestas a historias ---
    def _mensaje(self, conn, cuenta: dict, ev: EventoEntrante, payload: dict) -> None:
        # La baja nunca la decide una regla ni el propósito: va directo al bot, que la aplica antes que nada.
        if ev.persona is None or es_baja(ev.texto or ""):
            return self.al_bot(ev, payload)
        ahora = self.reloj()
        tipo = (
            "MENCION_HISTORIA"
            if ev.mencion_historia
            else "RESPUESTA_HISTORIA"
            if ev.respuesta_a_historia
            else "MENSAJE"
        )
        reglas = self._reglas(conn, cuenta)
        if not reglas:
            return self._por_proposito(conn, cuenta, ev, payload, tipo, ahora)
        id_ext = ev.mensaje_id or ev.id_proveedor
        primero = not conn.execute(
            """SELECT 1 FROM portero_evento WHERE cuenta_id=%s AND tipo='MENSAJE' AND estado='PROCESADO'
            AND payload#>>'{persona,id_externo}'=%s AND id_externo<>%s LIMIT 1""",
            (cuenta["id"], ev.persona.id_externo, ev.evento_id),
        ).fetchone()
        estado, ya = self._estado(conn, cuenta["id"], ev.persona.id_externo, None, ahora)
        er = flujo.evento_de_mensaje(ev, str(cuenta["id"]), tipo, primero, ya)
        plan = flujo.planificar(er, reglas, estado, ahora)
        nuevas = self._interacciones(conn, cuenta, ev, plan, tipo, id_ext, reglas)
        g = plan.ganadora
        if g is None:
            return self._por_proposito(conn, cuenta, ev, payload, tipo, ahora)
        if nuevas.get(g.regla_id) is None:
            return  # ya estaba procesado: reprocesar no repite nada
        interaccion_id = nuevas[g.regla_id]
        if plan.vencida:
            conn.execute(
                "UPDATE portero_interaccion SET motivo=%s WHERE id=%s",
                (flujo.MOTIVO_VENTANA_DM, interaccion_id),
            )
            return self._por_proposito(conn, cuenta, ev, payload, tipo, ahora)
        if g.resultado == "DERIVADO":
            return self.al_bot(ev, payload, derivar=True)
        if plan.dm:
            if g.resultado == "COINCIDIO":
                self._contacto(conn, cuenta, ev, plan, ahora)
            conn.execute(
                "UPDATE portero_interaccion SET pierna_privada='PENDIENTE' WHERE id=%s", (interaccion_id,)
            )
            self._disparo_dm(conn, cuenta, ev, plan, tipo)
            return
        if g.resultado == "COINCIDIO":
            self._contacto(conn, cuenta, ev, plan, ahora)
        silencio = plan.regla and any(a.get("accion") == "IGNORAR" for a in plan.regla.acciones)
        if not silencio:
            # Etiquetar o recursos: la conversación sigue su curso, ahora por el propósito de la cuenta (con
            # la campaña de la regla, si la tiene).
            self._por_proposito(conn, cuenta, ev, payload, tipo, ahora, regla=plan.regla)

    def _por_proposito(
        self, conn, cuenta: dict, ev: EventoEntrante, payload: dict, tipo: str, ahora: datetime, regla=None
    ) -> None:
        """Ninguna regla atendió el mensaje (o la que ganó no define cómo seguir): manda el propósito de la
        cuenta.

        Una persona que contesta en las 24 horas siguientes a un mensaje que una regla con campaña le mandó
        continúa esa conversación (no es un mensaje directo): va al bot con la campaña de esa regla aunque
        la cuenta no tenga propósito. Todo lo demás lo decide el `ResolutorDeFlujo`; ante una configuración
        inválida, `NINGUNO`."""
        cuenta_p = proposito.cuenta_de_fila(cuenta)
        decidido = (
            proposito.flujo_tras_regla(
                proposito.ReglaCampana(regla.campana_modo, regla.campana_codigo), cuenta_p
            )
            if regla is not None
            else proposito.flujo_de_cuenta(cuenta_p)
        )
        if decidido.tipo == proposito.NINGUNO:
            previa = self._campana_que_abrio_una_regla(conn, cuenta, ev, ahora)
            if previa:
                return self.al_bot(ev, payload, campana_codigo=previa)
        ESTRATEGIAS.obtener(decidido.tipo).ejecutar(self, conn, cuenta, ev, payload, decidido, tipo)

    def _campana_que_abrio_una_regla(
        self, conn, cuenta: dict, ev: EventoEntrante, ahora: datetime
    ) -> str | None:
        fila = conn.execute(
            """SELECT COALESCE(i.campana_codigo, g.campana_codigo) AS campana
            FROM portero_interaccion i LEFT JOIN portero_regla g ON g.id = i.regla_id
            WHERE i.cuenta_id=%s AND i.persona_externa=%s AND i.regla_id IS NOT NULL
            AND i.resultado='COINCIDIO'
            AND i.pierna_privada IN ('PENDIENTE','ENVIADA','INCIERTA') AND i.creado_en > %s
            AND COALESCE(i.campana_codigo, g.campana_codigo) IS NOT NULL
            ORDER BY i.creado_en DESC LIMIT 1""",
            (cuenta["id"], ev.persona.id_externo, ahora - CONTINUACION),
        ).fetchone()
        return fila["campana"] if fila else None

    def enlace_whatsapp(
        self, conn, cuenta: dict, ev: EventoEntrante, campana_codigo: str | None
    ) -> str | None:
        from renaser_conversacion.dominio.redes import interlocutor_red

        if not self.numero or not cuenta["cuenta_canal_id"]:
            return None
        token = emitir_token(
            conn, cuenta["cuenta_canal_id"], interlocutor_red(cuenta["red"], ev.persona.id_externo)
        )
        if not token:
            return None
        return vinculo.enlace_whatsapp(self.numero, token, campana_codigo=campana_codigo)

    def _disparo_dm(self, conn, cuenta: dict, ev: EventoEntrante, plan: flujo.Plan, tipo: str) -> None:
        etiqueta = next((e.datos.get("etiqueta") for e in plan.etiquetas), plan.regla.etiqueta)
        self.enviar_dm(
            conn,
            cuenta,
            ev,
            plan.dm,
            regla_id=str(plan.regla.id),
            campana=plan.regla.campana_codigo,
            etiqueta=etiqueta,
        )

    def enviar_dm(
        self,
        conn,
        cuenta: dict,
        ev: EventoEntrante,
        efecto: Efecto,
        *,
        regla_id: str,
        campana: str | None,
        etiqueta: str | None = None,
        enlace: str | None = None,
    ) -> None:
        """Abre la conversación con un mensaje directo (DISPARO sin comentario): lo envía el bot, único
        emisor."""
        contenido = flujo.contenido_privado(
            efecto, lambda: enlace or self.enlace_whatsapp(conn, cuenta, ev, campana)
        )
        cuerpo = {
            "evento_id": f"{ev.evento_id}:disparo",
            "red": ev.red.upper(),
            "cuenta_externa": ev.cuenta_externa,
            "ocurrio_en": ev.ocurrio_en.isoformat(),
            "persona": {
                "id_externo": ev.persona.id_externo,
                **({"usuario": ev.persona.usuario[:64]} if ev.persona.usuario else {}),
            },
            "crudo_hash": crudo_hash(ev, {"disparo": ev.evento_id}),
            "tipo": "DISPARO",
            "regla_id": regla_id,
            "contenido_inicial": contenido,
            "ventana": "MENSAJERIA_24H",
        }
        if ev.texto:
            cuerpo["texto_origen"] = ev.texto[:1000]
        if campana:
            cuerpo["campana_codigo"] = campana
        if etiqueta:
            cuerpo["etiqueta"] = str(etiqueta)[:64]
        self._entregar(cuerpo, cuerpo["evento_id"])

    def _comentario(self, conn, cuenta: dict, ev: EventoEntrante) -> None:
        ahora = self.reloj()
        reglas = self._reglas(conn, cuenta)
        estado, ya = self._estado(conn, cuenta["id"], ev.persona.id_externo, ev.comentario_id, ahora)
        er = flujo.evento_de_comentario(ev, str(cuenta["id"]), ya)
        plan = flujo.planificar(er, reglas, estado, ahora)
        nuevas = self._interacciones(conn, cuenta, ev, plan, "COMENTARIO", ev.comentario_id, reglas)
        g = plan.ganadora
        if g is None:
            if not plan.resolucion.visibles():
                self._interaccion_sin_regla(conn, cuenta, ev, "No hay ninguna regla para este comentario")
            return
        if nuevas.get(g.regla_id) is None:
            return  # ya estaba procesado: reprocesar no repite nada
        interaccion_id = nuevas[g.regla_id]
        if plan.vencida:
            conn.execute(
                """UPDATE portero_interaccion SET pierna_privada='VENCIDA', pierna_publica='SALTADA',
                motivo=%s WHERE id=%s""",
                (flujo.MOTIVO_VENTANA, interaccion_id),
            )
            return
        if g.resultado == "COINCIDIO":
            self._contacto(conn, cuenta, ev, plan, ahora)
        if plan.publica:
            envio_id = uuid4()
            envios.encolar(
                conn,
                envio_id=envio_id,
                red=cuenta["red"],
                cuenta_externa=cuenta["id_externo"],
                comentario_id=ev.comentario_id,
                contenido={"texto": plan.publica.datos["texto"]},
                publica=True,
                origen="portero",
            )
            conn.execute(
                "UPDATE portero_interaccion SET envio_publico_id=%s WHERE id=%s", (envio_id, interaccion_id)
            )
        if plan.privada:
            self._disparo(conn, cuenta, ev, plan)

    def _disparo(self, conn, cuenta: dict, ev: EventoEntrante, plan: flujo.Plan) -> None:
        contenido = flujo.contenido_privado(
            plan.privada, lambda: self.enlace_whatsapp(conn, cuenta, ev, plan.regla.campana_codigo)
        )
        payload = {"disparo": ev.evento_id}
        cuerpo = {
            "evento_id": f"{ev.evento_id}:disparo",
            "red": ev.red.upper(),
            "cuenta_externa": ev.cuenta_externa,
            "ocurrio_en": ev.ocurrio_en.isoformat(),
            "persona": {
                "id_externo": ev.persona.id_externo,
                **({"usuario": ev.persona.usuario[:64]} if ev.persona.usuario else {}),
            },
            "crudo_hash": crudo_hash(ev, payload),
            "tipo": "DISPARO",
            "comentario_id": ev.comentario_id,
            "regla_id": str(plan.regla.id),
            "contenido_inicial": contenido,
            "ventana": "PRIVADA_7D",
        }
        if ev.publicacion:
            cuerpo["publicacion"] = ev.publicacion
        if plan.regla.campana_codigo:
            cuerpo["campana_codigo"] = plan.regla.campana_codigo
        etiqueta = next((e.datos.get("etiqueta") for e in plan.etiquetas), plan.regla.etiqueta)
        if etiqueta:
            cuerpo["etiqueta"] = str(etiqueta)[:64]
        self._entregar(cuerpo, cuerpo["evento_id"])

    def _contacto(self, conn, cuenta: dict, ev: EventoEntrante, plan: flujo.Plan, ahora: datetime) -> None:
        etiqueta = next(
            (e.datos.get("etiqueta") for e in plan.etiquetas), plan.regla.etiqueta if plan.regla else None
        )
        sobre.encolar(
            conn,
            "interacciones",
            {
                "contactos": [
                    {
                        "red": cuenta["red"],
                        "cuenta": f"cuenta:{cuenta['red']}:{cuenta['id_externo']}",
                        "id_externo": ev.persona.id_externo,
                        "usuario": ev.persona.usuario,
                        "campana": plan.regla.campana_codigo if plan.regla else None,
                        "regla": plan.regla.id if plan.regla else None,
                        "publicacion": ev.publicacion,
                        "etiqueta": etiqueta,
                        "ocurrio_en": ev.ocurrio_en.isoformat(),
                    }
                ],
            },
        )

    def agregados_para_el_crm(self, dias: int = 2) -> int:
        """Sobre con los valores ABSOLUTOS del embudo de los últimos días (el CRM los reemplaza).

        Se cuentan PERSONAS únicas por etapa (no comentarios), recalculadas desde las interacciones y los
        vínculos confirmados: repetir o reprocesar no suma, y un vínculo revocado resta."""
        ahora = self.reloj()
        desde = _fecha_lima(ahora) - timedelta(days=dias)
        inicio = datetime.combine(desde, datetime.min.time(), tzinfo=UTC) + timedelta(hours=5)
        with self.almacen.conexion() as conn:
            hechos: list[embudo.Hecho] = []
            for i in conn.execute(
                """SELECT cuenta_id, regla_id, persona_externa, COALESCE(publicacion_externa,'') AS pub,
                resultado,
                pierna_publica, pierna_privada, creado_en FROM portero_interaccion
                WHERE regla_id IS NOT NULL AND creado_en >= %s""",
                (inicio,),
            ):
                for etapa in embudo.etapas_de_interaccion(
                    i["resultado"], i["pierna_publica"], i["pierna_privada"]
                ):
                    hechos.append(
                        embudo.Hecho(
                            _fecha_lima(i["creado_en"]),
                            str(i["cuenta_id"]),
                            i["pub"],
                            str(i["regla_id"]),
                            i["persona_externa"],
                            etapa,
                        )
                    )
            # WHATSAPP: la persona confirmó su vínculo; se atribuye a su última interacción que coincidió.
            for k in conn.execute(
                """SELECT DISTINCT ON (k.id) k.usado_en, k.cuenta_id, k.persona_externa,
                COALESCE(i.publicacion_externa,'') AS pub, i.regla_id
                FROM portero_vinculo_token k JOIN portero_interaccion i
                ON i.cuenta_id=k.cuenta_id AND i.persona_externa=k.persona_externa AND i.regla_id IS NOT NULL
                AND i.resultado IN ('COINCIDIO','DERIVADO') AND i.creado_en <= k.usado_en
                WHERE k.usado_en >= %s AND k.revocado_en IS NULL ORDER BY k.id, i.creado_en DESC""",
                (inicio,),
            ):
                hechos.append(
                    embudo.Hecho(
                        _fecha_lima(k["usado_en"]),
                        str(k["cuenta_id"]),
                        k["pub"],
                        str(k["regla_id"]),
                        k["persona_externa"],
                        "WHATSAPP",
                    )
                )
            conteos = embudo.agregar(hechos)
            previos = {
                (f["fecha"], str(f["cuenta_id"]), f["publicacion_externa"], str(f["regla_id"]), f["etapa"])
                for f in conn.execute("SELECT * FROM portero_embudo_dia WHERE fecha >= %s", (desde,))
            }
            for clave in previos - conteos.keys():
                conteos[clave] = (
                    0  # lo que ya se informó y ahora no existe (vínculo revocado): el CRM lo baja
                )
            if not conteos:
                return 0
            conn.execute("DELETE FROM portero_embudo_dia WHERE fecha >= %s", (desde,))
            for (fecha, cuenta, pub, regla, etapa), n in conteos.items():
                conn.execute(
                    """INSERT INTO portero_embudo_dia
                    (fecha, cuenta_id, publicacion_externa, regla_id, etapa, personas)
                    VALUES (%s,%s,%s,%s,%s,%s)""",
                    (fecha, cuenta, pub, regla, etapa, n),
                )
            filas = conn.execute(
                """SELECT e.*, c.red, c.id_externo FROM portero_embudo_dia e
                JOIN portero_cuenta c ON c.id=e.cuenta_id WHERE e.fecha >= %s ORDER BY e.fecha""",
                (desde,),
            ).fetchall()
            sobre.encolar(
                conn,
                "interacciones",
                {
                    "agregados": [
                        {
                            "fecha": f["fecha"].isoformat(),
                            "cuenta": f"cuenta:{f['red']}:{f['id_externo']}",
                            "publicacion": f["publicacion_externa"] or "sin-publicacion",
                            "regla": str(f["regla_id"]),
                            "etapa": f["etapa"],
                            "personas": f["personas"],
                        }
                        for f in filas
                    ]
                },
            )
        return len(filas)


def _fecha_lima(t: datetime) -> date:
    return (t.astimezone(UTC) - timedelta(hours=5)).date()
