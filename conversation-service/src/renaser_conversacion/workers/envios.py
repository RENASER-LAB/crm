from uuid import uuid4

from psycopg.types.json import Jsonb
from pydantic import ValidationError

from renaser_conversacion.dominio import asistente
from renaser_conversacion.dominio.atencion import inicio_ventana_humana
from renaser_conversacion.dominio.contratos import AutorizacionRef
from renaser_conversacion.dominio.envio_dudoso import frena
from renaser_conversacion.dominio.modelos import ahora, digest
from renaser_conversacion.dominio.politica import rechazar
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, token_propio
from renaser_conversacion.infraestructura.meta import RechazoCanal, id_medio
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto
from renaser_conversacion.infraestructura.remoto import remoto_configurado


def motivo_aviso_final(razon: str | None, aut: dict | None, momento, version: int) -> str | None:
    """Aviso final de EX v2 (spec 014, C-8 y C-10) revalidado al despachar, con los motivos del contrato.

    Su envío vence con `caducaEn` (la vigencia de su autorización) o con la ventana que había al recibirlo,
    lo que llegue antes; la política común lo llama `solicitud_caducada`. Se nombra por la causa:
    `caducaEn` vencido → `autorizacion_caducada`; la ventana cerrada → `sin_plantilla`. Con la versión 1
    de vuelta, el pendiente caduca sin enviarse."""
    if razon == "solicitud_caducada" and aut is not None:
        return "autorizacion_caducada" if aut["valid_until"] <= momento else "sin_plantilla"
    if not razon and version != 2:
        return "autorizacion_caducada"
    return razon


# Los archivos del chat (spec 053) salen por su propia fila: Meta puede tardar en bajarlos y nadie más espera.
# En un mismo chat, lo que el equipo escribió antes sale antes, vaya por la fila que vaya.
ES_ARCHIVO = "(e.contenido ? 'archivo_id')"
SIN_ADELANTARSE = """NOT EXISTS(SELECT 1 FROM envio previo WHERE previo.conversacion_id=e.conversacion_id
    AND previo.estado='PENDIENTE' AND previo.origen='MANUAL' AND e.origen='MANUAL'
    AND previo.created_at<e.created_at
    AND (previo.contenido ? 'archivo_id')<>(e.contenido ? 'archivo_id'))"""


class Despachador:
    def __init__(self, almacen, canal, remoto=None, archivos: bool | None = None):
        """`archivos`: True despacha solo los archivos del chat, False todo lo demás y None, todo."""
        self.almacen, self.canal, self.archivos = almacen, canal, archivos
        self.fila = (
            "true"
            if archivos is None
            else f"{ES_ARCHIVO if archivos else 'NOT ' + ES_ARCHIVO} AND {SIN_ADELANTARSE}"
        )
        # Redes sociales (spec 014): el portero ejecuta lo que el bot decide. Sin él, solo WhatsApp.
        self.remoto = remoto if remoto is not None else remoto_configurado()
        self._anunciados: set = set()

    FALTA_PLANTILLA = "Falta la plantilla en la cuenta de {nombre}"

    def _token(self, cuenta: dict) -> str | None:
        """El token propio del número (spec 025); None usa el global del canal. Si el guardado no se puede
        descifrar el mensaje no sale: es un rechazo seguro, jamás se manda con el token de otro número."""
        try:
            return token_propio(cuenta, self.almacen.settings)
        except ErrorCifrado:
            raise RechazoCanal("token_no_descifrable") from None

    @classmethod
    def _plantilla_faltante(cls, conn, envio: dict, cuenta: dict) -> str | None:
        """«Falta la plantilla en la cuenta de X» cuando la plantilla existe en otro número del ámbito pero
        no en este. Solo para números con nombre (los de la spec 025); los demás conservan su motivo."""
        if not cuenta["nombre"]:
            return None
        existe = conn.execute(
            """SELECT 1 FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id<>%s AND nombre=%s
            AND idioma=%s AND estado='APROBADA' LIMIT 1""",
            (
                envio["ambito"],
                envio["cuenta_id"],
                envio["contenido"].get("name"),
                envio["contenido"].get("language"),
            ),
        ).fetchone()
        return cls.FALTA_PLANTILLA.format(nombre=cuenta["nombre"]) if existe else None

    # Cuántas conversaciones recuerda el despachador para no repetir el «escribiendo…» de una burbuja.
    MAX_ANUNCIADOS = 500

    def anunciar_escritura(self) -> None:
        """Spec 041 (FR-23): «escribiendo…» antes de cada burbuja con hora de salida, donde el canal lo
        ofrezca. Mejor esfuerzo: sin soporte no hace nada y un fallo jamás impide ni retrasa un envío."""
        pedir = getattr(self.canal, "escribiendo", None)
        if pedir is None:
            return
        try:
            with self.almacen.conexion() as conn:
                filas = conn.execute(
                    """SELECT DISTINCT ON (e.conversacion_id) e.id,e.cuenta_id,e.conversacion_id,
                    i.interlocutor,a.cuenta_externa,coalesce(a.via,'meta') AS via,a.token_cifrado,
                    (SELECT m.provider_message_id FROM mensaje m
                     WHERE m.conversacion_id=e.conversacion_id AND m.direccion='ENTRANTE'
                     ORDER BY m.secuencia DESC LIMIT 1) AS entrante
                    FROM envio e JOIN conversacion c ON c.id=e.conversacion_id
                    JOIN identidad_canal i ON i.id=c.identidad_id JOIN cuenta_canal a ON a.id=e.cuenta_id
                    WHERE e.estado='PENDIENTE' AND e.no_antes_de>now()+interval '1 second'
                    AND c.atencion='AUTOMATICA' AND a.estado='ACTIVO' AND NOT a.bot_pausado
                    ORDER BY e.conversacion_id,e.no_antes_de LIMIT 20"""
                ).fetchall()
        except Exception:
            return
        for fila in filas:
            if fila["id"] in self._anunciados or not fila["entrante"]:
                continue
            if len(self._anunciados) >= self.MAX_ANUNCIADOS:
                self._anunciados.clear()
            self._anunciados.add(fila["id"])
            try:
                token = None
                try:
                    token = self._token(fila)
                except RechazoCanal:
                    continue
                pedir({**fila, "token": token} if token else dict(fila))
            except Exception:
                continue  # el indicador es un adorno: nunca frena un envío

    def _reserva_s(self, envio: dict) -> int:
        ajustes = self.almacen.settings
        return ajustes.archivo_lease_s if "archivo_id" in envio["contenido"] else ajustes.lease_seconds

    def una_vez(self) -> bool:
        if not self.archivos:
            self.anunciar_escritura()
        with self.almacen.conexion() as conn:
            conn.execute("""UPDATE envio SET estado='INCIERTO',motivo='lease_despacho_vencido',
                revision=revision+1
                WHERE estado='DESPACHANDO' AND lease_until<now()""")
        with self.almacen.conexion() as conn:
            # Spec 041: una burbuja del agente sale a su hora (`no_antes_de`); sin hora (NULL) sale ya, en el
            # orden de siempre.
            # Spec 045: un aviso de EX (`ex:`) no sale mientras espera la confirmación de activación (`exa:`)
            # de su conversación, aunque las dos se encolaran en la misma transacción.
            envio = conn.execute(f"""SELECT e.* FROM envio e WHERE e.estado='PENDIENTE' AND {self.fila}
                AND (e.no_antes_de IS NULL OR e.no_antes_de<=now())
                AND NOT EXISTS(SELECT 1 FROM envio otro WHERE otro.conversacion_id=e.conversacion_id
                  AND {frena("otro")})
                AND NOT (e.idempotency_key LIKE 'ex:%' AND EXISTS(SELECT 1 FROM envio conf
                  WHERE conf.conversacion_id=e.conversacion_id AND conf.estado='PENDIENTE'
                  AND conf.idempotency_key LIKE 'exa:%'))
                ORDER BY coalesce(e.no_antes_de,e.created_at) LIMIT 1""").fetchone()
            if not envio:
                return False
            operador = None
            if envio["origen"] == "MANUAL" and envio["operador_envio"]:
                # Mismo orden que las acciones humanas: operador -> sujeto -> cuenta -> conversación.
                operador = conn.execute(
                    "SELECT id,ambito,scopes,cuentas FROM operador WHERE id=%s AND activo FOR SHARE",
                    (envio["operador_envio"],),
                ).fetchone()
            identidad = conn.execute(
                """SELECT i.interlocutor FROM conversacion c
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE c.id=%s""",
                (envio["conversacion_id"],),
            ).fetchone()
            # Orden persistente: sujeto -> cuenta -> conversación -> envío.
            bloquear_sujeto(conn, envio["ambito"], identidad["interlocutor"])
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (envio["cuenta_id"],)
            ).fetchone()
            convo = conn.execute(
                """SELECT c.*,i.interlocutor FROM conversacion c
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE c.id=%s FOR UPDATE OF c""",
                (envio["conversacion_id"],),
            ).fetchone()
            envio = conn.execute(
                f"""SELECT * FROM envio WHERE id=%s AND estado='PENDIENTE'
                AND NOT EXISTS(SELECT 1 FROM envio otro WHERE otro.conversacion_id=%s
                    AND {frena("otro")})
                AND NOT (idempotency_key LIKE 'ex:%%' AND EXISTS(SELECT 1 FROM envio conf
                    WHERE conf.conversacion_id=%s AND conf.estado='PENDIENTE'
                    AND conf.idempotency_key LIKE 'exa:%%'))
                FOR UPDATE SKIP LOCKED""",
                (envio["id"], convo["id"], convo["id"]),
            ).fetchone()
            if envio is None:
                return False
            if envio["origen"] == "MANUAL" and (
                not operador
                or operador["id"] != envio["operador_envio"]
                or operador["ambito"] != envio["ambito"]
                or envio["cuenta_id"] not in operador["cuentas"]
                or "chat:send" not in operador["scopes"]
            ):
                conn.execute(
                    """UPDATE envio SET estado='RECHAZADO',motivo='operador_no_autorizado',
                    revision=revision+1 WHERE id=%s""",
                    (envio["id"],),
                )
                return True
            aut = None
            try:
                referencia = AutorizacionRef.model_validate(envio["autorizacion"])
                aut = conn.execute(
                    "SELECT * FROM autorizacion_envio WHERE id=%s FOR SHARE", (referencia.id,)
                ).fetchone()
            except ValidationError:
                pass
            plantilla = None
            if envio["contenido"].get("type") == "template":
                plantilla = conn.execute(
                    """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s
                    AND nombre=%s AND idioma=%s FOR SHARE""",
                    (
                        envio["ambito"],
                        envio["cuenta_id"],
                        envio["contenido"].get("name"),
                        envio["contenido"].get("language"),
                    ),
                ).fetchone()
            suprimido = suprimida(conn, envio["ambito"], convo["interlocutor"])
            enviados = conn.execute(
                """SELECT count(*) AS n FROM envio WHERE conversacion_id=%s
                AND estado IN ('DESPACHANDO','ACEPTADO','INCIERTO') AND created_at>now()-interval '1 hour'
                AND (origen='MANUAL')=%s""",
                (convo["id"], envio["origen"] == "MANUAL"),
            ).fetchone()["n"]
            momento = ahora()
            razon = rechazar(
                envio
                | convo
                # Lo que escribe el equipo se juzga con la ventana humana (la fecha real del último mensaje
                # de la persona, también el importado); el bot sigue con `ultima_entrada`.
                | ({"ultima_entrada": inicio_ventana_humana(convo)} if envio["origen"] == "MANUAL" else {})
                | {
                    "fase": cuenta["fase"],
                    "estado_cuenta": cuenta["estado"],
                    "bot_pausado": cuenta["bot_pausado"],
                    "suprimido": suprimido,
                    "envios_hora": enviados,
                    # El equipo y el bot tienen topes aparte (spec 052): ninguno gasta el del otro.
                    "limite": self.almacen.settings.manual_limit
                    if envio["origen"] == "MANUAL"
                    else self.almacen.settings.response_limit,
                    "autorizacion_ref": envio["autorizacion"],
                    "autorizacion_local": aut,
                    "plantilla_local": plantilla,
                },
                momento,
            )
            if razon == "plantilla_no_aprobada" and plantilla is None:
                razon = self._plantilla_faltante(conn, envio, cuenta) or razon
            if (
                not razon
                and str(envio["idempotency_key"]).startswith("ex:")
                and convo["ultima_entrada"] is None
                and not conn.execute(
                    """SELECT 1 FROM envio WHERE conversacion_id=%s AND idempotency_key LIKE 'exa:%%'
                    AND estado='ACEPTADO'""",
                    (convo["id"],),
                ).fetchone()
            ):
                # Spec 045: a quien nunca escribió no le llega un aviso de EX antes de `avisos_activados`.
                # Si la confirmación no salió (rechazada), el aviso tampoco sale.
                razon = "sin_confirmacion"
            if str(envio["idempotency_key"]).startswith("exr:"):
                razon = motivo_aviso_final(razon, aut, momento, self.almacen.settings.ex_version)
            medio = None
            medio_id = id_medio(envio["contenido"])
            if not razon and medio_id:
                # El canal recibe bytes privados propios; jamás una URL ni un medio de otra conversación.
                medio = conn.execute(
                    """SELECT id,mime,contenido,sha256 FROM medio_saliente WHERE id=%s AND ambito=%s
                    AND conversacion_id=%s AND eliminado_at IS NULL AND expires_at>now()""",
                    (medio_id, envio["ambito"], convo["id"]),
                ).fetchone()
                if medio is None:
                    razon = "medio_no_disponible"
            if not razon:
                # Spec 038 (C3): `{asistente}` se resuelve con el nombre que el número tiene AHORA, antes de
                # salir; las plantillas de Meta no se tocan. El historial guarda lo que la persona recibió.
                contenido = asistente.aplicar(envio["contenido"], cuenta)
                if contenido is not envio["contenido"]:
                    envio = envio | {"contenido": contenido}
                    conn.execute(
                        """UPDATE mensaje SET contenido=%s,texto=%s,payload_hash=%s,revision=revision+1
                        WHERE id=%s AND ambito=%s""",
                        (
                            Jsonb(contenido),
                            contenido.get("body", contenido.get("caption", "")),
                            digest(contenido),
                            envio["mensaje_id"],
                            envio["ambito"],
                        ),
                    )
            if razon:
                conn.execute(
                    "UPDATE envio SET estado='RECHAZADO',motivo=%s,revision=revision+1 WHERE id=%s",
                    (razon, envio["id"]),
                )
                if envio["origen"] == "POSTULACION":
                    # Un aviso final revalidado al despachar (BAJA, revocación, caducaEn) queda OMITIDO
                    # con el motivo (spec 014, C-8).
                    conn.execute(
                        """UPDATE evento_resultado_ex SET estado='OMITIDO',motivo=%s,revision=revision+1
                        WHERE envio_id=%s AND estado='ENCOLADO'""",
                        (razon, envio["id"]),
                    )
                return True
            token = uuid4()
            conn.execute(
                """UPDATE envio SET estado='DESPACHANDO',worker_token=%s,
                lease_until=now()+(%s * interval '1 second'),revision=revision+1 WHERE id=%s""",
                (token, self._reserva_s(envio), envio["id"]),
            )
        # La llamada externa sucede después del commit. Un resultado desconocido jamás se reintenta a ciegas.
        encolado = False
        try:
            salida = envio | {
                "interlocutor": convo["interlocutor"],
                "cuenta_externa": cuenta["cuenta_externa"],
                # Por dónde sale el número: `meta` (directo) o `ycloud`. Lo elige el selector del canal.
                "via": cuenta.get("via") or "meta",
            }
            if envio["destino_remoto"] == "portero":
                if self.remoto is None:
                    raise RechazoCanal("portero_no_configurado")
                # El portero acepta y encola; la entrega llega por acuse (POST /v1/acuses).
                self.remoto.enviar(salida)
                provider_id, estado, motivo, encolado = None, "DESPACHANDO", None, True
            else:
                if propio := self._token(cuenta):
                    salida["token"] = propio
                if medio is not None:
                    salida["medio"] = {
                        "id": medio["id"],
                        "mime": medio["mime"],
                        "contenido": bytes(medio["contenido"]),
                        "sha256": medio["sha256"],
                    }
                provider_id = self.canal.enviar(salida)
                estado, motivo = "ACEPTADO", None
        except RechazoCanal as rechazo:
            provider_id, estado, motivo = None, "RECHAZADO", rechazo.motivo
            if rechazo.motivo == "plantilla_inexistente" and cuenta["nombre"]:
                # Meta no la tiene en ESTA cuenta de WhatsApp. No se reintenta por otro número (spec 025).
                motivo = self.FALTA_PLANTILLA.format(nombre=cuenta["nombre"])
        except Exception:
            provider_id, estado, motivo = None, "INCIERTO", "resultado_externo_desconocido"
        with self.almacen.conexion() as conn:
            if encolado:
                # Sigue DESPACHANDO hasta el acuse; si el plazo vence, el barrido inicial lo deja INCIERTO.
                conn.execute(
                    """UPDATE envio SET lease_until=now()+(%s * interval '1 second'),revision=revision+1
                    WHERE id=%s AND worker_token=%s AND estado='DESPACHANDO'""",
                    (self.remoto.plazo_acuse_s, envio["id"], token),
                )
                return True
            conn.execute(
                # En un INCIERTO, `lease_until` guarda desde cuándo no se sabe (`envio_dudoso.DUDOSO_DESDE`).
                """UPDATE envio SET estado=%s,provider_id=%s,motivo=%s,
                lease_until=CASE WHEN %s THEN now() END,
                revision=revision+1 WHERE id=%s AND worker_token=%s AND estado='DESPACHANDO'""",
                (estado, provider_id, motivo, estado == "INCIERTO", envio["id"], token),
            )
        return True
