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
"""

from datetime import timedelta
from uuid import UUID

from psycopg import errors
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.contrato_ex import RecordatorioEX
from renaser_conversacion.dominio.envios_crm import EnviosCRM
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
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
