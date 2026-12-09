"""Recordatorios de EX a los invitados de Drive que no postularon (V97 de EX;
`contracts/integracion-ex-v1.md`, «Recordatorios a invitados»).

EX decide a quién, cuándo (9:00–20:00 de Lima) y cuántos (100 al día); aquí no se repite nada de eso. El
bot solo envía la plantilla `continuar_postulacion` y, después, le cuenta a EX cómo terminó en Meta
(`workers/postulantes.ResultadosRecordatoriosEX`). Una invitación recibe como mucho un WhatsApp: el
`recordatorioId` es la clave de idempotencia y un repetido idéntico no envía otra vez.

**La autorización.** La persona no escribió al bot ni aceptó nada en el portal: la base legal, decidida en
EX el 02/12/2026, es que postuló por una plataforma de empleo y el mensaje lo dice; es un aviso de utilidad
sobre su propia postulación, una sola vez, con BAJA. Cada recordatorio crea su propia `autorizacion_envio`
con finalidad POSTULACION (la de la política para el origen POSTULACION), válida solo para ese envío (24 h) y
con ese origen como evidencia. La plantilla debe estar en `plantilla_autorizada` con finalidad POSTULACION:
la sincronización con Meta la crea como TRAMITE, así que hay que cambiarla a mano una vez
(`meta/plantillas/README.md`); mientras no, el bot responde `503 finalidad_plantilla_invalida`.

**Respuestas.** `202` solo si el envío quedó en cola (PENDIENTE). Cada invitación admite un solo
WhatsApp y EX da por FALLIDO para siempre cualquier 4xx (solo reintenta 5xx, 429 y 401), así que un 4xx
definitivo se reserva a lo que depende de la persona y no se arregla reintentando (`DEFINITIVOS`): hoy,
que el número escribió BAJA al bot (`409 SUPRIMIDO`, se guarda OMITIDO y se responde igual a cada
repetición). Un teléfono que no es E.164 ya es `400 validacion` antes de llegar aquí, y un número que Meta
rechaza se sabe al despachar y le llega a EX como resultado RECHAZADO. Todo lo demás es del propio bot
(configuración o estado: plantilla sin aprobar, sin sincronizar o con otra finalidad, número pausado, tope
por hora, una persona del equipo atendiendo…): `503` reintentable con el motivo en `code`, sin guardar
nada, para que el reintento de EX con el mismo `recordatorioId`, ya arreglado, salga normalmente.

**Si la persona contesta** («gracias por el interés», «retiro mi candidatura»…), el bot general no sabe de
qué le hablan: la conversación pasa a una persona del equipo sin que el bot diga nada
(`pasar_a_persona_si_responde`, al ingresar el mensaje). La regla: es el **primer** mensaje de la persona
después del recordatorio, el recordatorio es lo **último** que el bot le escribió (o sea, nada del bot
después) y salió hace menos de `RESPUESTA_VIGENTE`. Ese pase (motivo `invitacion_ex`) no vuelve solo al
bot por tiempo: solo cuando alguien del equipo lo devuelve o lo cierra. La BAJA se procesa antes, como
siempre, y no pasa a nadie; tampoco quien ya tiene su propio flujo de postulante (vínculo activo o espera
vigente de EX). Una reacción, un sticker o un texto de solo emojis (`politica.es_gesto`) no es una
respuesta: no abre el pase, no cuenta como «primer mensaje» y el bot tampoco lo contesta.

**Si después postula** (EX anuncia una espera y la persona escribe, o EX la vincula), el pase de la
invitación ya no tiene sentido: `devolver_al_bot_si_postula` lo cierra y devuelve la conversación al bot
(desde PENDIENTE_HUMANO o CERRADA) para que funcione el flujo de postulantes sin que nadie pulse Devolver.
Si alguien del equipo la tomó (TOMADA, o el pase ATENDIDO), se respeta a esa persona.
"""

from datetime import timedelta
from uuid import UUID

from psycopg import errors
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.contrato_ex import RecordatorioEX
from renaser_conversacion.dominio.envios_crm import EnviosCRM
from renaser_conversacion.dominio.gestos import GESTO_SQL
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.pase_motivos import INVITACION_EX
from renaser_conversacion.dominio.postulantes import PostulantesEX, _auditar, cuenta_ex, interlocutor_de
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

PLANTILLA = "continuar_postulacion"
IDIOMA = "es"
# Lo que dura la autorización y el envío: si no sale en un día, ya no tiene sentido (EX vence a las 72 h).
VIGENCIA = timedelta(hours=24)
# La evidencia de la autorización: la base legal decidida en EX (spec whatsapp-a-invitados-que-no-postularon).
BASE_LEGAL = (
    "La persona postuló por {plataforma} a «{vacante}» y RENASER le envió la invitación por correo. Aviso de "
    "utilidad sobre su propia postulación, una sola vez, con la opción BAJA."
)
VERSION_BASE_LEGAL = "ex-v97-invitados-1"
# Hasta cuándo una respuesta se toma como respuesta al recordatorio (y pasa a una persona). Pasado eso, sin
# nada más del bot en medio, la persona escribe por otra cosa y la atiende el bot como a cualquiera.
RESPUESTA_VIGENTE = timedelta(days=30)
# Lo que depende de la persona y no se arregla reintentando: el recordatorio queda consumido (OMITIDO) y
# EX lo guarda como FALLIDO. Solo estos motivos dan un 4xx.
DEFINITIVOS = {"baja": ("SUPRIMIDO", "Ese número escribió BAJA al bot", 409)}
# Lo que es del propio bot (su configuración o su estado) y se arregla sin que la persona haga nada: `503`
# reintentable, sin guardar nada. La lista es la de los motivos de `politica.rechazar` que puede dar un
# recordatorio; un motivo que no esté en ninguna de las dos también se trata como reintentable, para no
# quemar una invitación por un error nuestro.
REINTENTABLES = frozenset(
    {
        # Configuración de la plantilla: sin sincronizar, sin aprobar, otra finalidad u otras variables.
        "plantilla_no_aprobada",
        "finalidad_plantilla_invalida",
        "variables_plantilla_invalidas",
        "contenido_invalido",
        # Estado del número y de la conversación.
        "numero_no_activo",
        "otro_dueno",
        "tope",
        "atencion_humana",
        # La autorización que el bot acaba de crear (no debería pasar; si pasa, es un error nuestro).
        "sin_autorizacion",
        "autorizacion_obsoleta",
        "autorizacion_ajena",
        "autorizacion_revocada",
        "autorizacion_caducada",
        "finalidad_no_autorizada",
        "sin_evidencia",
        "solicitud_caducada",
        "proposito_no_habilitado",
        # Reglas de otros orígenes que un recordatorio (plantilla, origen POSTULACION) no debería tocar.
        "revision_obsoleta",
        "cuenta_pausada",
        "operador_no_responsable",
        "ventana_cerrada",
        "campana_requiere_plantilla",
    }
)


def no_disponible(motivo: str) -> ErrorDominio:
    return ErrorDominio(motivo, "El bot no puede enviarlo ahora; reintentar", 503, True)


def rechazo(estado: str, motivo: str | None) -> ErrorDominio | None:
    """La respuesta de un recordatorio ya guardado; None si quedó ENCOLADO (202). Solo se guarda OMITIDO
    con un motivo de `DEFINITIVOS`; cualquier otro (de una versión anterior) se responde como reintentable."""
    if estado == "ENCOLADO":
        return None
    if motivo in DEFINITIVOS:
        return ErrorDominio(*DEFINITIVOS[motivo])
    return no_disponible(motivo or "rechazado")


def distinto() -> ErrorDominio:
    return ErrorDominio("RECORDATORIO_DISTINTO", "Ese recordatorioId ya llegó con otro contenido", 409)


class RecordatoriosEX:
    """`POST /v1/ex/recordatorios`, ya con la firma comprobada y el cuerpo validado."""

    def __init__(self, almacen):
        self.almacen = almacen
        self.postulantes = PostulantesEX(almacen)

    def recordar(self, body: RecordatorioEX) -> UUID:
        """Encola la plantilla, como mucho una vez por `recordatorioId`. Igual responde lo mismo (sin enviar
        otra vez); con otro contenido, `409 RECORDATORIO_DISTINTO`. Lo que no sale queda registrado
        (OMITIDO) y se responde después del commit, para que el repetido reciba la misma respuesta."""
        huella = digest(body.model_dump(mode="json"))
        interlocutor = interlocutor_de(body.telefono)
        with self.almacen.conexion() as conn:
            cuenta = cuenta_ex(conn)
            ambito = cuenta["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor)
            previo = conn.execute(
                "SELECT huella,estado,motivo FROM recordatorio_ex WHERE recordatorio_id=%s",
                (body.recordatorioId,),
            ).fetchone()
            if previo:
                igual = previo["huella"] == huella
                error = rechazo(previo["estado"], previo["motivo"]) if igual else distinto()
            else:
                error = self._nuevo(conn, ambito, cuenta, body, huella, interlocutor)
        if error:
            raise error
        return body.recordatorioId

    def _nuevo(self, conn, ambito, cuenta, body: RecordatorioEX, huella: str, interlocutor: str):
        cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta["id"],)).fetchone()
        suprimido = bool(
            conn.execute(
                "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
            ).fetchone()
        )
        if cuenta["estado"] != "ACTIVO":
            # Pausado, por conectar o desconectado (spec 025): el despachador lo rechazaría.
            raise no_disponible("numero_no_activo")
        envio = autorizacion = c = None
        if suprimido:
            # Sin conversación ni autorización: a un número de baja no se le crea nada.
            motivo = "baja"
        else:
            c = EnviosCRM._conversacion(conn, cuenta, interlocutor)
            autorizacion = self._autorizar(conn, cuenta, c, body)
            contenido = {
                "type": "template",
                "name": PLANTILLA,
                "language": IDIOMA,
                "variables": {"1": body.nombre, "2": body.vacante, "3": body.plataforma},
                "url_button": str(body.vacanteId),
            }
            plantilla = conn.execute(
                """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s
                AND nombre=%s AND idioma=%s FOR SHARE""",
                (ambito, cuenta["id"], PLANTILLA, IDIOMA),
            ).fetchone()
            try:
                envio = self.postulantes._crear_envio(
                    conn,
                    cuenta,
                    c,
                    autorizacion,
                    contenido,
                    ahora() + VIGENCIA,
                    plantilla,
                    f"exn:{body.recordatorioId}",
                    huella,
                    {"recordatorio_id": str(body.recordatorioId)},
                )
            except ErrorDominio:
                # La misma clave con otro número: no compartió el lock, no es el mismo recordatorio.
                raise distinto() from None
            motivo = envio["motivo"] if envio["estado"] == "RECHAZADO" else None
            if motivo and motivo not in DEFINITIVOS:
                # Configuración o estado del bot: se deshace todo (la conversación nueva, la autorización y el
                # envío rechazado) y el reintento de EX con el mismo recordatorioId decide de nuevo.
                raise no_disponible(motivo)
        estado = "OMITIDO" if motivo else "ENCOLADO"
        parametros = {"nombre": body.nombre, "vacante": body.vacante, "plataforma": body.plataforma}
        try:
            with conn.transaction():
                fila = conn.execute(
                    """INSERT INTO recordatorio_ex(id,ambito,cuenta_id,recordatorio_id,huella,telefono,
                    vacante_id,parametros,estado,motivo,conversacion_id,envio_id,autorizacion_id)
                    VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) RETURNING id""",
                    (
                        nuevo_id(),
                        ambito,
                        cuenta["id"],
                        body.recordatorioId,
                        huella,
                        body.telefono,
                        body.vacanteId,
                        Jsonb(parametros),
                        estado,
                        motivo,
                        c["id"] if c else None,
                        envio["id"] if envio else None,
                        autorizacion["id"] if autorizacion else None,
                    ),
                ).fetchone()
        except errors.UniqueViolation:
            raise distinto() from None
        _auditar(
            conn,
            ambito,
            "ex:recordatorio",
            fila["id"],
            {
                "recordatorio_id": str(body.recordatorioId),
                "vacante_id": body.vacanteId,
                "estado": estado,
                "motivo": motivo,
                "envio_id": str(envio["id"]) if envio else None,
                "autorizacion_id": str(autorizacion["id"]) if autorizacion else None,
            },
        )
        return rechazo(estado, motivo)

    @staticmethod
    def _autorizar(conn, cuenta: dict, c: dict, body: RecordatorioEX) -> dict:
        """La autorización POSTULACION de este único envío, con el origen (la plataforma de empleo) como
        evidencia. No es un vínculo: no abre avisos de EX ni vale para otro mensaje."""
        momento = ahora()
        evidencia = {
            "texto": BASE_LEGAL.format(plataforma=body.plataforma, vacante=body.vacante),
            "version": VERSION_BASE_LEGAL,
            "origen": "EX",
            "tipo": "PLATAFORMA_EMPLEO",
            "alcance": "RECORDATORIO",
            "plataforma": body.plataforma,
            "recordatorioId": str(body.recordatorioId),
            "vacanteId": body.vacanteId,
            "recibidoEn": momento.isoformat(),
        }
        return conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until) VALUES(%s,%s,%s,%s,'POSTULACION',%s,%s) RETURNING *""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                c["interlocutor"],
                Jsonb(evidencia),
                momento + VIGENCIA,
            ),
        ).fetchone()


def responde_al_recordatorio(conn, conversacion_id, mensaje_id) -> dict | None:
    """El recordatorio al que contesta `mensaje_id` (recién ingresado), o None. Ver la regla arriba: el
    recordatorio salió (o pudo salir) y es el último mensaje del bot, `mensaje_id` es lo primero que la
    persona escribe después (sin contar reacciones, stickers ni emojis sueltos) y la persona no tiene un
    vínculo activo ni una espera vigente de EX (eso es de su propio flujo de postulante)."""
    return conn.execute(
        """SELECT r.recordatorio_id,r.parametros FROM recordatorio_ex r
        JOIN envio e ON e.id=r.envio_id JOIN mensaje s ON s.id=e.mensaje_id
        JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE r.conversacion_id=%(c)s AND r.estado='ENCOLADO'
        AND e.estado NOT IN ('PENDIENTE','RECHAZADO') AND s.created_at>now()-%(vigente)s
        AND s.secuencia=(SELECT max(secuencia) FROM mensaje WHERE conversacion_id=%(c)s
                         AND direccion='SALIENTE' AND procedencia='VIVO')
        AND NOT EXISTS(SELECT 1 FROM mensaje m WHERE m.conversacion_id=%(c)s AND m.direccion='ENTRANTE'
                       AND m.procedencia='VIVO' AND m.secuencia>s.secuencia AND m.id<>%(m)s
                       AND NOT """
        + GESTO_SQL
        + """)
        AND NOT EXISTS(SELECT 1 FROM vinculo_postulante v WHERE v.ambito=c.ambito
                       AND v.telefono='+'||i.interlocutor AND v.estado='ACTIVO')
        AND NOT EXISTS(SELECT 1 FROM espera_postulante w WHERE w.ambito=c.ambito
                       AND w.telefono='+'||i.interlocutor AND w.caduca_en>now())
        ORDER BY s.secuencia DESC LIMIT 1""",
        {"c": conversacion_id, "m": mensaje_id, "vigente": RESPUESTA_VIGENTE},
    ).fetchone()


def pasar_a_persona_si_responde(
    conn, conversacion_id, mensaje_id, texto: str | None, *, gesto: bool = False, al_dia: bool = False
) -> bool:
    """Al ingresar un mensaje que no es BAJA, en la transacción del ingreso: si contesta al recordatorio,
    la conversación espera a una persona (PENDIENTE_HUMANO, pase `invitacion_ex`) y el bot no responde.
    Solo desde AUTOMATICA: si ya la tiene o la espera alguien del equipo, no cambia nada. Un `gesto`
    (reacción, sticker, solo emojis) no abre el pase y, si no había nada pendiente (`al_dia`), tampoco
    abre un turno: el bot general no le contesta con su menú a un 👍 a la invitación."""
    from renaser_conversacion.dominio.atencion import auditar
    from renaser_conversacion.infraestructura.pases import pases

    c = conn.execute(
        """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE c.id=%s""",
        (conversacion_id,),
    ).fetchone()
    if c["atencion"] != "AUTOMATICA" or c["equipo"]:
        return False
    recordatorio = responde_al_recordatorio(conn, conversacion_id, mensaje_id)
    if not recordatorio:
        return False
    if gesto:
        if al_dia:
            conn.execute(
                """UPDATE conversacion SET procesada_hasta=ultima_entrada_secuencia,revision=revision+1
                WHERE id=%s""",
                (conversacion_id,),
            )
        return False
    conn.execute(
        """UPDATE conversacion SET atencion='PENDIENTE_HUMANO',operador_id=NULL,worker_token=NULL,
        lease_until=NULL,revision=revision+1 WHERE id=%s""",
        (conversacion_id,),
    )
    auditar(
        conn,
        c,
        "canal",
        "atencion:derivar",
        {
            "origen": "respuesta_recordatorio_ex",
            "recordatorio_id": str(recordatorio["recordatorio_id"]),
            "message_id": str(mensaje_id),
        },
    )
    parametros = recordatorio["parametros"] or {}
    pases().abrir(
        conn,
        c,
        motivo=INVITACION_EX,
        ultimo=texto,
        marca=None,
        nombre=parametros.get("nombre"),
        evento=parametros.get("vacante"),
    )
    return True


def devolver_al_bot_si_postula(conn, conversacion_id, *, hasta: int | None = None, postula: bool = False):
    """Quien contestó a la invitación y después postula en EX: el pase `invitacion_ex` se cierra y la
    conversación vuelve al bot (AUTOMATICA, sin responsable) para que el flujo de postulantes la atienda.

    Solo si el estado actual viene **de ese pase** (el último de la conversación) y nadie del equipo la tomó:
    - pase ABIERTO: espera a una persona (PENDIENTE_HUMANO) sin responsable; con responsable es una toma
      con un envío en vuelo (`Atencion.comando`) y se respeta;
    - pase CERRADO: el último comando de atención de la conversación (tomar, devolver o cerrar) es el
      `atencion:cerrar` que cerró ese pase (misma transacción, misma hora). Si después la devolvieron y
      alguien la tomó y la cerró por su cuenta, ese cierre es de esa persona y no se pisa;
    - pase ATENDIDO (TOMADA): se respeta.

    `postula` dice que quien llama ya sabe que postuló (vincula); si no, se comprueba una espera vigente o
    un vínculo activo del número.
    `hasta` es hasta qué mensaje se da por visto (el ingreso deja sin ver el que acaba de entrar, para que
    el bot lo atienda); sin él, todo. Devuelve la conversación actualizada, o None si no cambió nada."""
    from renaser_conversacion.dominio.atencion import auditar
    from renaser_conversacion.infraestructura.pases import pases

    c = conn.execute(
        """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
        WHERE c.id=%s""",
        (conversacion_id,),
    ).fetchone()
    if c["atencion"] not in ("PENDIENTE_HUMANO", "CERRADA"):
        return None
    pase = conn.execute(
        """SELECT motivo,estado,resuelto_en FROM pase_humano WHERE conversacion_id=%s
        ORDER BY abierto_en DESC LIMIT 1""",
        (conversacion_id,),
    ).fetchone()
    if not pase or pase["motivo"] != INVITACION_EX or not _estado_del_pase(conn, c, pase):
        return None
    if (
        not postula
        and not conn.execute(
            """SELECT 1 FROM vinculo_postulante WHERE ambito=%(a)s AND telefono=%(t)s AND estado='ACTIVO'
        UNION ALL SELECT 1 FROM espera_postulante WHERE ambito=%(a)s AND telefono=%(t)s
        AND caduca_en>now()""",
            {"a": c["ambito"], "t": "+" + c["interlocutor"]},
        ).fetchone()
    ):
        return None
    actualizada = conn.execute(
        """UPDATE conversacion SET atencion='AUTOMATICA',operador_id=NULL,worker_token=NULL,lease_until=NULL,
        procesada_hasta=greatest(procesada_hasta,coalesce(%s,ultima_entrada_secuencia)),revision=revision+1
        WHERE id=%s RETURNING *""",
        (hasta, conversacion_id),
    ).fetchone()
    pases().cerrar(conn, c, "ex")
    auditar(conn, c, "ex", "atencion:devolver", {"origen": "postula_en_ex", "anterior": c["atencion"]})
    return actualizada


def _estado_del_pase(conn, c: dict, pase: dict) -> bool:
    """¿La atención actual (PENDIENTE_HUMANO o CERRADA) es la de ese pase `invitacion_ex`? Ver arriba."""
    if pase["estado"] == "ABIERTO":
        return c["atencion"] == "PENDIENTE_HUMANO" and c["operador_id"] is None
    if pase["estado"] != "CERRADO":
        return False
    ultimo = conn.execute(
        """SELECT accion,created_at FROM auditoria WHERE ambito=%s AND entidad=%s
        AND accion IN ('atencion:tomar','atencion:devolver','atencion:cerrar')
        ORDER BY created_at DESC LIMIT 1""",
        (c["ambito"], str(c["id"])),
    ).fetchone()
    return (
        bool(ultimo) and ultimo["accion"] == "atencion:cerrar" and ultimo["created_at"] == pase["resuelto_en"]
    )
