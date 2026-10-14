"""Postulantes de EX por WhatsApp (spec 007): números anunciados, vínculos, avisos y bajas.

Las respuestas a postulantes son textos fijos armados con lo que devuelve EX: no pasan por la IA,
no van a atención humana y no mandan nada al CRM de Java. El bot solo consulta a EX por números
anunciados o ya vinculados.

Orden de locks, el de siempre: sujeto -> cuenta -> conversación -> envío. Toda llamada aceptada de
EX, cada vínculo creado o cerrado, cada aviso (y su destino) y cada baja dejan rastro en `auditoria`,
sin el teléfono.
"""

from dataclasses import dataclass, field
from datetime import timedelta
from uuid import UUID

from psycopg import errors
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.contrato_ex import AvisoEX, EsperaEX, NovedadEX, RevocacionEX
from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import rechazar
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

MODELO = "postulantes-v1"
ACTOR = "ex"
ORIGEN_ENVIO = "POSTULACION"
TIPO_BAJA, ORIGEN_BAJA, ENTIDAD_BAJA = "baja.ex", "conversation-service", "baja_ex"
# Plantilla de utilidad por tipo de aviso, con 1 = nombre de pila y 2 = título de la vacante.
PLANTILLAS = {"PRUEBA_DISPONIBLE": "prueba_disponible_postulante", "POSTULACION_AVANZA": "avance_postulacion"}
VIGENCIA_AUTORIZACION = timedelta(days=365)
TERMINADO_RECIENTE = timedelta(days=30)
VENTANA = timedelta(hours=24)
MARGEN_VENTANA = timedelta(hours=1)
TOPE_DIARIO = 5
INICIO_DIA_LIMA = "date_trunc('day', now() AT TIME ZONE 'America/Lima') AT TIME ZONE 'America/Lima'"

CIERRE_BIENVENIDA = (
    "Escríbenos cuando quieras para saber cómo va. Y cuando te toque hacer algo, te lo diremos por "
    "aquí. Si quieres dejar de recibir estos mensajes, escribe BAJA."
)
OTRAS_DUDAS = "Para otras dudas sobre tu proceso, responde al último correo que te enviamos."
SIN_PROCESOS = (
    "No tienes procesos activos con avisos por WhatsApp. Puedes ver todo en el portal, en «Mis procesos»."
)
SIN_EX = "Ahora no podemos consultar tu proceso. Inténtalo en unos minutos o revisa el portal."


def telefono_de(interlocutor: str) -> str:
    return "+" + interlocutor


def interlocutor_de(telefono: str) -> str:
    return telefono.removeprefix("+")


def _linea(novedad: NovedadEX) -> str:
    return f"Tu postulación a {novedad.vacante}: {novedad.texto}"


def bienvenida(nombre: str, novedades: list[NovedadEX]) -> str:
    """Al vincular: una línea por novedad, en el orden de EX."""
    return "\n".join([f"¡Hola, {nombre}! Ya estamos conectados.", *map(_linea, novedades), CIERRE_BIENVENIDA])


def novedades_texto(novedades: list[NovedadEX]) -> str:
    """En cada mensaje posterior; sin novedades, «sin procesos activos»."""
    if not novedades:
        return SIN_PROCESOS
    return "\n".join([*map(_linea, novedades), OTRAS_DUDAS])


def cede(entradas: list[dict]) -> bool:
    """Botones, respuestas rápidas de plantilla y Flows siguen el flujo de siempre.

    El enlace de campaña se consulta aparte (`atribucion_campana`). La inscripción escrita a mano no
    hace ceder el paso: el mensaje ya escrito del portal lleva el título de la vacante.
    """
    return any(m["tipo"] in ("interactive", "button") for m in entradas)


@dataclass(frozen=True)
class EfectosVinculo:
    """Lo que `Cola.completar` aplica en la transacción del turno, con la respuesta de `/vinculos`."""

    telefono: str
    wamid: str
    postulaciones: tuple[str, ...] = field(default_factory=tuple)
    marcar: bool = False


def cuenta_ex(conn) -> dict:
    """El número de RENASER que atiende a los postulantes: el único en NUEVO.

    EX mantiene la beta apagada hasta que el número esté en NUEVO; mientras no haya exactamente uno,
    las llamadas de EX reciben `503` reintentable.
    """
    filas = conn.execute(
        "SELECT * FROM cuenta_canal WHERE proveedor='whatsapp' AND fase='NUEVO' ORDER BY id LIMIT 2"
    ).fetchall()
    if len(filas) != 1:
        raise ErrorDominio("ex_cuenta_no_disponible", "No hay un único número en NUEVO para EX", 503, True)
    return filas[0]


def _auditar(conn, ambito: str, accion: str, entidad, datos: dict):
    auditar(conn, {"ambito": ambito, "id": entidad}, ACTOR, accion, datos)


def estado_turno(conn, turno: dict) -> dict:
    """Lo que el paso necesita saber del número, en una sola lectura."""
    telefono = telefono_de(turno["interlocutor"])
    clave = (turno["ambito"], turno["cuenta_id"], telefono)
    campana = conn.execute(
        "SELECT EXISTS(SELECT 1 FROM atribucion_campana WHERE mensaje_id=ANY(%s)) AS si",
        ([m["id"] for m in turno["entradas"]],),
    ).fetchone()["si"]
    esperas = conn.execute(
        """SELECT postulacion_ref FROM espera_postulante WHERE ambito=%s AND cuenta_id=%s
        AND telefono=%s AND caduca_en>now() ORDER BY created_at""",
        clave,
    ).fetchall()
    activos = conn.execute(
        """SELECT postulacion_ref FROM vinculo_postulante WHERE ambito=%s AND cuenta_id=%s
        AND telefono=%s AND estado='ACTIVO' ORDER BY created_at""",
        clave,
    ).fetchall()
    terminado = conn.execute(
        """SELECT EXISTS(SELECT 1 FROM vinculo_postulante WHERE ambito=%s AND cuenta_id=%s
        AND telefono=%s AND estado='CERRADO' AND motivo_cierre='PROCESO_TERMINADO'
        AND cerrado_at>now()-%s) AS si""",
        (*clave, TERMINADO_RECIENTE),
    ).fetchone()["si"]
    return {
        "telefono": telefono,
        "campana": campana,
        "esperas": [r["postulacion_ref"] for r in esperas],
        "activos": [r["postulacion_ref"] for r in activos],
        "terminado": terminado,
    }


def aplicar_vinculo(conn, turno: dict, efectos: EfectosVinculo) -> bool:
    """Dentro de `Cola.completar`, ya validado el turno. Devuelve si la conversación queda marcada.

    Crea un vínculo activo, con su autorización POSTULACION, por cada postulación de EX que no lo
    tuviera. La evidencia es el consentimiento de la espera de esa postulación (o, si EX devuelve una
    que el bot no tenía anunciada, el del último anuncio del número). Borra las esperas del número.
    """
    ambito, telefono = turno["ambito"], efectos.telefono
    esperas = conn.execute(
        """SELECT * FROM espera_postulante WHERE ambito=%s AND telefono=%s
        ORDER BY created_at, revision""",
        (ambito, telefono),
    ).fetchall()
    por_ref = {e["postulacion_ref"]: e for e in esperas}
    for ref in efectos.postulaciones:
        if conn.execute(
            """SELECT 1 FROM vinculo_postulante WHERE ambito=%s AND telefono=%s AND postulacion_ref=%s
            AND estado='ACTIVO'""",
            (ambito, telefono, ref),
        ).fetchone():
            continue
        espera = por_ref.get(ref) or (esperas[-1] if esperas else None)
        if espera is None:
            # Sin consentimiento que respalde la autorización no hay vínculo.
            auditar(conn, turno, MODELO, "ex:vinculo_sin_consentimiento", {"postulacionRef": ref})
            continue
        evidencia = {
            "texto": espera["consentimiento_texto"],
            "version": espera["consentimiento_version"],
            "aceptadoEn": espera["consentimiento_aceptado_en"].isoformat(),
            "origen": "EX",
            "tipo": espera["consentimiento_tipo"],
            "postulacionRef": ref,
            "wamid": efectos.wamid,
        }
        if espera["postulacion_ref"] != ref:
            evidencia["consentimientoDe"] = espera["postulacion_ref"]
        autorizacion_id, vinculo_id = nuevo_id(), nuevo_id()
        conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until) VALUES(%s,%s,%s,%s,'POSTULACION',%s,%s)""",
            (
                autorizacion_id,
                ambito,
                turno["cuenta_id"],
                turno["interlocutor"],
                Jsonb(evidencia),
                ahora() + VIGENCIA_AUTORIZACION,
            ),
        )
        conn.execute(
            """INSERT INTO vinculo_postulante(id,ambito,cuenta_id,conversacion_id,autorizacion_id,telefono,
            postulacion_ref,wamid) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                vinculo_id,
                ambito,
                turno["cuenta_id"],
                turno["id"],
                autorizacion_id,
                telefono,
                ref,
                efectos.wamid,
            ),
        )
        auditar(
            conn,
            turno,
            MODELO,
            "ex:vinculo_creado",
            {"vinculo_id": str(vinculo_id), "autorizacion_id": str(autorizacion_id), "postulacionRef": ref},
        )
    conn.execute("DELETE FROM espera_postulante WHERE ambito=%s AND telefono=%s", (ambito, telefono))
    return efectos.marcar


def al_suprimir(conn, almacen, ambito: str, interlocutor: str) -> bool:
    """En la transacción del ingreso, solo la primera vez que el número se suprime.

    Si el número tiene o tuvo un vínculo (o espera uno), cierra sus vínculos (motivo BAJA), revoca sus
    autorizaciones POSTULACION, borra sus esperas y encola el aviso a EX (`baja_ex`), que procesa
    `BajasEX`. El trabajo conserva el número, como la supresión.
    """
    # Import tardío: la cola depende del almacén, que llama aquí durante el ingreso.
    from renaser_conversacion.workers.cola import ColaIntegracion

    telefono = telefono_de(interlocutor)
    tuvo = conn.execute(
        """SELECT EXISTS(SELECT 1 FROM vinculo_postulante WHERE ambito=%s AND telefono=%s)
        OR EXISTS(SELECT 1 FROM espera_postulante WHERE ambito=%s AND telefono=%s) AS si""",
        (ambito, telefono, ambito, telefono),
    ).fetchone()["si"]
    if not tuvo:
        return False
    cerrados = conn.execute(
        """UPDATE vinculo_postulante SET estado='CERRADO',cerrado_at=now(),motivo_cierre='BAJA',
        revision=revision+1 WHERE ambito=%s AND telefono=%s AND estado='ACTIVO'
        RETURNING id,conversacion_id,postulacion_ref""",
        (ambito, telefono),
    ).fetchall()
    conn.execute(
        """UPDATE autorizacion_envio SET estado='REVOCADA',revision=revision+1
        WHERE ambito=%s AND interlocutor=%s AND finalidad='POSTULACION' AND estado='VIGENTE'""",
        (ambito, interlocutor),
    )
    conn.execute("DELETE FROM espera_postulante WHERE ambito=%s AND telefono=%s", (ambito, telefono))
    for v in cerrados:
        _auditar(
            conn,
            ambito,
            "ex:vinculo_cerrado",
            v["conversacion_id"],
            {"vinculo_id": str(v["id"]), "postulacionRef": v["postulacion_ref"], "motivo": "BAJA"},
        )
    payload = {"telefono": telefono}
    entidad = nuevo_id()
    sobre = SobreIntegracion(
        schema_version=1,
        event_id=nuevo_id(),
        type=TIPO_BAJA,
        origin=ORIGEN_BAJA,
        occurred_at=ahora(),
        ambito=ambito,
        entity_type=ENTIDAD_BAJA,
        entity_id=entidad,
        entity_version=1,
        correlation_id=nuevo_id(),
        payload=payload,
        payload_hash=digest(payload),
    )
    ColaIntegracion(almacen).encolar(sobre, conn=conn)
    _auditar(conn, ambito, "ex:baja_encolada", entidad, {"vinculos_cerrados": len(cerrados)})
    return True


class PostulantesEX:
    """Lo que EX pide al bot por `/v1/ex/*`, ya con la firma comprobada y el cuerpo validado."""

    def __init__(self, almacen):
        self.almacen = almacen

    def esperar(self, body: EsperaEX) -> None:
        """Guarda el anuncio. Repetido para el mismo número y postulación, renueva su caducidad y su
        consentimiento."""
        c = body.consentimiento
        with self.almacen.conexion() as conn:
            cuenta = cuenta_ex(conn)
            ambito = cuenta["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor_de(body.telefono))
            fila = conn.execute(
                """INSERT INTO espera_postulante(id,ambito,cuenta_id,telefono,postulacion_ref,caduca_en,
                consentimiento_tipo,consentimiento_version,consentimiento_texto,consentimiento_aceptado_en)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT(ambito,telefono,postulacion_ref) DO UPDATE SET cuenta_id=EXCLUDED.cuenta_id,
                caduca_en=EXCLUDED.caduca_en,consentimiento_tipo=EXCLUDED.consentimiento_tipo,
                consentimiento_version=EXCLUDED.consentimiento_version,
                consentimiento_texto=EXCLUDED.consentimiento_texto,
                consentimiento_aceptado_en=EXCLUDED.consentimiento_aceptado_en,
                revision=espera_postulante.revision+1 RETURNING id,revision""",
                (
                    nuevo_id(),
                    ambito,
                    cuenta["id"],
                    body.telefono,
                    body.postulacionRef,
                    body.caducaEn,
                    c.tipo,
                    c.version,
                    c.texto,
                    c.aceptadoEn,
                ),
            ).fetchone()
            _auditar(
                conn,
                ambito,
                "ex:espera",
                fila["id"],
                {
                    "postulacionRef": body.postulacionRef,
                    "caducaEn": body.caducaEn.isoformat(),
                    "consentimiento_version": c.version,
                    "renovada": fila["revision"] > 1,
                },
            )

    def avisar(self, body: AvisoEX) -> UUID:
        """Idempotente por `avisoId`: igual responde lo mismo; con otro contenido, `409 aviso_distinto`."""
        huella = digest(body.model_dump(mode="json"))
        interlocutor = interlocutor_de(body.telefono)
        with self.almacen.conexion() as conn:
            cuenta = cuenta_ex(conn)
            ambito = cuenta["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor)
            previo = conn.execute("SELECT huella FROM aviso_ex WHERE aviso_id=%s", (body.avisoId,)).fetchone()
            if previo:
                if previo["huella"] != huella:
                    raise ErrorDominio("aviso_distinto", "Ese avisoId ya llegó con otro contenido", 409)
                return body.avisoId
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta["id"],)
            ).fetchone()
            vinculo = conn.execute(
                """SELECT * FROM vinculo_postulante WHERE ambito=%s AND telefono=%s AND postulacion_ref=%s
                AND estado='ACTIVO'""",
                (ambito, body.telefono, body.postulacionRef),
            ).fetchone()
            suprimido = bool(
                conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
                ).fetchone()
            )
            hoy = conn.execute(
                f"""SELECT count(*) AS n FROM aviso_ex WHERE ambito=%s AND postulacion_ref=%s
                AND estado='ENCOLADO' AND created_at>=({INICIO_DIA_LIMA})""",  # noqa: S608
                (ambito, body.postulacionRef),
            ).fetchone()["n"]
            motivo = (
                "baja"
                if suprimido
                else "sin_vinculo"
                if not vinculo
                else "tope_diario"
                if hoy >= TOPE_DIARIO
                else None
            )
            envio = None if motivo else self._encolar(conn, cuenta, vinculo, body, huella)
            try:
                with conn.transaction():
                    fila = conn.execute(
                        """INSERT INTO aviso_ex(id,ambito,cuenta_id,aviso_id,huella,telefono,postulacion_ref,
                        tipo,parametros,estado,motivo,conversacion_id,envio_id)
                        VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) RETURNING id""",
                        (
                            nuevo_id(),
                            ambito,
                            cuenta["id"],
                            body.avisoId,
                            huella,
                            body.telefono,
                            body.postulacionRef,
                            body.tipo,
                            Jsonb({"nombre": body.nombre, "vacante": body.vacante, "texto": body.texto}),
                            "OMITIDO" if motivo else "ENCOLADO",
                            motivo,
                            vinculo["conversacion_id"] if vinculo else None,
                            envio["id"] if envio else None,
                        ),
                    ).fetchone()
            except errors.UniqueViolation:
                # El mismo avisoId para otro número: no compartió lock, no es el mismo aviso.
                raise ErrorDominio("aviso_distinto", "Ese avisoId ya llegó con otro contenido", 409) from None
            _auditar(
                conn,
                ambito,
                "ex:aviso",
                fila["id"],
                {
                    "aviso_id": str(body.avisoId),
                    "postulacionRef": body.postulacionRef,
                    "tipo": body.tipo,
                    "estado": "OMITIDO" if motivo else "ENCOLADO",
                    "motivo": motivo,
                    "envio_id": str(envio["id"]) if envio else None,
                    "envio_estado": envio["estado"] if envio else None,
                },
            )
        return body.avisoId

    def _encolar(self, conn, cuenta: dict, vinculo: dict, body: AvisoEX, huella: str) -> dict:
        """Molde de `EnviosCRM.solicitar`: mensaje saliente, envío POSTULACION y política común."""
        c = conn.execute(
            """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE c.id=%s FOR UPDATE OF c""",
            (vinculo["conversacion_id"],),
        ).fetchone()
        aut = conn.execute(
            "SELECT * FROM autorizacion_envio WHERE id=%s FOR SHARE", (vinculo["autorizacion_id"],)
        ).fetchone()
        momento = ahora()
        cierre = c["ultima_entrada"] + VENTANA if c["ultima_entrada"] else None
        plantilla = None
        if cierre is not None and cierre - momento >= MARGEN_VENTANA:
            contenido, valid_until = {"type": "text", "body": body.texto}, cierre
        else:
            nombre = PLANTILLAS[body.tipo]
            contenido = {
                "type": "template",
                "name": nombre,
                "language": "es",
                "variables": {"1": body.nombre, "2": body.vacante},
            }
            valid_until = momento + VENTANA
            plantilla = conn.execute(
                """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s
                AND nombre=%s AND idioma='es' FOR SHARE""",
                (cuenta["ambito"], cuenta["id"], nombre),
            ).fetchone()
        enviados = conn.execute(
            """SELECT count(*) AS n FROM envio WHERE conversacion_id=%s
            AND estado IN ('PENDIENTE','DESPACHANDO','ACEPTADO','INCIERTO')
            AND created_at>now()-interval '1 hour'""",
            (c["id"],),
        ).fetchone()["n"]
        revision = c["revision"] + 1
        referencia = {"id": str(aut["id"]), "revision": aut["revision"]} if aut else None
        razon = rechazar(
            c
            | {
                "revision": revision,
                "fase": cuenta["fase"],
                "bot_pausado": cuenta["bot_pausado"],
                "suprimido": False,
                "origen": ORIGEN_ENVIO,
                "expected_revision": revision,
                "operador_envio": None,
                "valid_until": valid_until,
                "envios_hora": enviados,
                "limite": self.almacen.settings.response_limit,
                "derivacion": False,
                "contenido": contenido,
                "autorizacion_ref": referencia,
                "autorizacion_local": aut,
                "plantilla_local": plantilla,
            },
            momento,
        )
        estado, motivo = ("RECHAZADO", razon) if razon else ("PENDIENTE", None)
        mensaje_id, envio_id = nuevo_id(), nuevo_id()
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
            (
                mensaje_id,
                c["ambito"],
                c["cuenta_id"],
                c["id"],
                c["secuencia"] + 1,
                contenido["type"],
                contenido.get("body", ""),
                Jsonb(contenido),
                digest(contenido),
                momento,
            ),
        )
        conn.execute(
            "UPDATE conversacion SET secuencia=secuencia+1,revision=%s WHERE id=%s", (revision, c["id"])
        )
        # El mensaje saliente sube la revisión: lo pendiente de esta conversación no queda obsoleto por
        # el aviso. Un turno en curso sí se descarta y se repite, como con cualquier mensaje nuevo.
        conn.execute(
            """UPDATE envio SET expected_revision=%s,revision=revision+1
            WHERE conversacion_id=%s AND estado='PENDIENTE' AND expected_revision=%s""",
            (revision, c["id"], c["revision"]),
        )
        try:
            with conn.transaction():
                row = conn.execute(
                    """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,
                    payload_hash,origen,contenido,autorizacion,expected_revision,valid_until,estado,motivo)
                    VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) RETURNING *""",
                    (
                        envio_id,
                        c["ambito"],
                        c["cuenta_id"],
                        c["id"],
                        mensaje_id,
                        f"ex:{body.avisoId}",
                        huella,
                        ORIGEN_ENVIO,
                        Jsonb(contenido),
                        Jsonb(referencia or {}),
                        revision,
                        valid_until,
                        estado,
                        motivo,
                    ),
                ).fetchone()
        except errors.UniqueViolation:
            raise ErrorDominio("aviso_distinto", "Ese avisoId ya llegó con otro contenido", 409) from None
        auditar(
            conn,
            c,
            ACTOR,
            "envio:postulacion",
            {
                "envio_id": str(envio_id),
                "aviso_id": str(body.avisoId),
                "contenido": contenido["type"],
                "estado": estado,
                "decision_politica": razon or "despacharia",
            },
        )
        return row

    def revocar(self, body: RevocacionEX) -> None:
        """Cierra el vínculo de esa postulación, revoca su autorización y borra la espera. Siempre 204."""
        with self.almacen.conexion() as conn:
            ambito = cuenta_ex(conn)["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor_de(body.telefono))
            cerrados = conn.execute(
                """UPDATE vinculo_postulante SET estado='CERRADO',cerrado_at=now(),motivo_cierre=%s,
                revision=revision+1 WHERE ambito=%s AND telefono=%s AND postulacion_ref=%s
                AND estado='ACTIVO' RETURNING id,conversacion_id,autorizacion_id""",
                (body.motivo, ambito, body.telefono, body.postulacionRef),
            ).fetchall()
            for v in cerrados:
                conn.execute(
                    """UPDATE autorizacion_envio SET estado='REVOCADA',revision=revision+1
                    WHERE id=%s AND estado='VIGENTE'""",
                    (v["autorizacion_id"],),
                )
                _auditar(
                    conn,
                    ambito,
                    "ex:vinculo_cerrado",
                    v["conversacion_id"],
                    {
                        "vinculo_id": str(v["id"]),
                        "postulacionRef": body.postulacionRef,
                        "motivo": body.motivo,
                    },
                )
            esperas = conn.execute(
                "DELETE FROM espera_postulante WHERE ambito=%s AND telefono=%s AND postulacion_ref=%s",
                (ambito, body.telefono, body.postulacionRef),
            ).rowcount
            borrados = {}
            if body.motivo == "BORRADO_DATOS":
                # Los mensajes siguen la retención del servicio (la conversación puede ser también de
                # eventos); la supresión y los trabajos baja_ex conservan el número.
                borrados["vinculos"] = conn.execute(
                    """UPDATE vinculo_postulante SET telefono=NULL,revision=revision+1
                    WHERE ambito=%s AND postulacion_ref=%s AND estado='CERRADO' AND telefono IS NOT NULL""",
                    (ambito, body.postulacionRef),
                ).rowcount
                borrados["avisos"] = conn.execute(
                    """UPDATE aviso_ex SET telefono=NULL,revision=revision+1
                    WHERE ambito=%s AND postulacion_ref=%s AND telefono IS NOT NULL""",
                    (ambito, body.postulacionRef),
                ).rowcount
            _auditar(
                conn,
                ambito,
                "ex:revocacion",
                body.postulacionRef,
                {
                    "postulacionRef": body.postulacionRef,
                    "motivo": body.motivo,
                    "vinculos_cerrados": len(cerrados),
                    "esperas_borradas": esperas,
                    "sin_telefono": borrados,
                },
            )

    def purgar_esperas(self, limite: int = 500) -> int:
        """Mantenimiento del worker: las esperas caducadas no cuentan y se borran."""
        with self.almacen.conexion() as conn:
            return conn.execute(
                """DELETE FROM espera_postulante WHERE id IN (SELECT id FROM espera_postulante
                WHERE caduca_en<=now() ORDER BY caduca_en LIMIT %s FOR UPDATE SKIP LOCKED)""",
                (limite,),
            ).rowcount
