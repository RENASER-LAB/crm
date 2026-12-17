"""Postulantes de EX por WhatsApp (spec 007): números anunciados, vínculos, avisos y bajas. Desde la
spec 014: el modo flujo normal y el contexto de la conversación, y los eventos finales de EX v2
(resultado y cierre de convocatoria) con su aviso.

Las respuestas a postulantes las compone el código con lo que devuelve EX (`postulantes_chat`); la IA
solo elige la acción. No mandan nada al CRM de Java. El bot solo consulta a EX por números anunciados
o ya vinculados.

Orden de locks, el de siempre: sujeto -> cuenta -> conversación -> envío. Toda llamada aceptada de
EX, cada vínculo creado o cerrado, cada aviso (y su destino) y cada baja dejan rastro en `auditoria`,
sin el teléfono.
"""

from dataclasses import dataclass, field
from datetime import datetime, timedelta
from uuid import UUID

from psycopg import errors
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.contrato_ex import (
    AvisoEX,
    EsperaEX,
    EventoResultadoEX,
    RevocacionEX,
    VinculacionEX,
)
from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import rechazar
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto, levantar_baja

MODELO = "postulantes-v1"
ACTOR = "ex"
ORIGEN_ENVIO = "POSTULACION"
TIPO_BAJA, ORIGEN_BAJA, ENTIDAD_BAJA = "baja.ex", "conversation-service", "baja_ex"
# Plantilla de utilidad por tipo de aviso, con 1 = nombre de pila y 2 = título de la vacante.
# PRUEBA_MAS_TIEMPO (EX V89: el equipo le dio más tiempo para la prueba del puesto) usa fuera de la
# ventana la de PRUEBA_DISPONIBLE, que dice algo cierto («tu prueba ya está disponible»), hasta que Meta
# apruebe `prueba_mas_tiempo_postulante`; entonces basta cambiar su nombre aquí.
PLANTILLAS = {
    "PRUEBA_DISPONIBLE": "prueba_disponible_postulante",
    "POSTULACION_AVANZA": "avance_postulacion",
    "PRUEBA_MAS_TIEMPO": "prueba_disponible_postulante",
    # Spec 034: la confirmación de `POST /v1/ex/vinculaciones` con ACTIVACION, con 1 = nombre de pila.
    "ACTIVACION": "avisos_activados",
}
# Las mismas palabras que `avisos_activados` (cuerpo y pie), para cuando la ventana de 24 h está abierta.
TEXTO_ACTIVACION = (
    "Hola {nombre}, listo: te avisaremos por aquí de tus procesos de selección y puedes escribirnos si "
    "tienes dudas. Responde BAJA para dejar de recibir estos mensajes."
)
# Una vinculación sin mensaje no tiene wamid: el vínculo guarda de dónde vino.
WAMID_PORTAL = "portal-ex:{motivo}"
# Vínculos cerrados que una vinculación no reabre (la postulación terminó o EX borró sus datos).
NO_SE_REABREN = ("PROCESO_TERMINADO", "BORRADO_DATOS")
VIGENCIA_AUTORIZACION = timedelta(days=365)
TERMINADO_RECIENTE = timedelta(days=30)
VENTANA = timedelta(hours=24)
MARGEN_VENTANA = timedelta(hours=1)
TOPE_DIARIO = 5
INICIO_DIA_LIMA = "date_trunc('day', now() AT TIME ZONE 'America/Lima') AT TIME ZONE 'America/Lima'"

SIN_PROCESOS = (
    "No tienes procesos activos con avisos por WhatsApp. Puedes ver todo en el portal, en «Mis procesos»."
)
SIN_EX = chat.SIN_EX
# Revocaciones que cancelan también el aviso final pendiente (C-7). PROCESO_TERMINADO no: es un cierre.
CANCELAN_AVISO_FINAL = ("DEJAR_DE_RECIBIR", "CAMBIO_CELULAR", "BORRADO_DATOS")


# Una confirmación (`avisos_activados` o su texto) que salió o va a salir: no rechazada.
CONFIRMACION_VIVA = ("PENDIENTE", "DESPACHANDO", "ACEPTADO", "INCIERTO")


def confirmada(conn, conversacion_id) -> bool:
    """Spec 045: si la conversación ya tiene una confirmación de activación que salió o va a salir."""
    return bool(
        conn.execute(
            """SELECT 1 FROM envio WHERE conversacion_id=%s AND idempotency_key LIKE 'exa:%%'
            AND estado=ANY(%s)""",
            (conversacion_id, list(CONFIRMACION_VIVA)),
        ).fetchone()
    )


def telefono_de(interlocutor: str) -> str:
    return "+" + interlocutor


def interlocutor_de(telefono: str) -> str:
    return telefono.removeprefix("+")


def cede(entradas: list[dict]) -> bool:
    """Un botón general, una respuesta rápida de plantilla o un Flow siguen el flujo de siempre. Una
    respuesta de la lista del chat de postulantes (`postulante:…`) no cede: la atiende el paso."""
    return chat.boton_general(entradas)


@dataclass(frozen=True)
class EfectosVinculo:
    """Lo que `Cola.completar` aplica en la transacción del turno, con la respuesta de `/vinculos`."""

    telefono: str
    wamid: str
    postulaciones: tuple[str, ...] = field(default_factory=tuple)
    marcar: bool = False


@dataclass(frozen=True)
class EfectosPostulante:
    """Lo que el paso de postulantes cambia en la conversación (spec 014), en la misma transacción que
    completa el turno: si el turno se descarta, no queda nada.

    `flujo_normal`: True entra en el modo flujo normal; False vuelve a postulación; None no lo toca.
    `contexto`: la selección, la pregunta pendiente y «Ver más»; None no lo toca y `{}` lo borra.
    """

    vinculo: EfectosVinculo | None = None
    flujo_normal: bool | None = None
    contexto: dict | None = None


def aplicar_efectos(conn, turno: dict, efectos) -> tuple[bool, bool | None, dict | None]:
    """Dentro de `Cola.completar`: el vínculo (si lo hay) y lo que cambia del modo y del contexto."""
    if isinstance(efectos, EfectosVinculo):
        return aplicar_vinculo(conn, turno, efectos), None, None
    marcar = aplicar_vinculo(conn, turno, efectos.vinculo) if efectos.vinculo else False
    contexto = efectos.contexto
    if efectos.flujo_normal:
        # Salir al flujo normal caduca la selección y lo pendiente (punto 34).
        contexto = {}
    return marcar, efectos.flujo_normal, contexto


def cuenta_ex(conn) -> dict:
    """El número de RENASER que atiende a los postulantes: el principal, si está en NUEVO.

    Los postulantes escriben al número principal (el de Meta); los números añadidos después (YCloud,
    coexistencia) no cambian a quién se atribuyen las llamadas de EX. Sin principal en NUEVO se usa el
    único número de WhatsApp en NUEVO. EX mantiene la beta apagada hasta que el número esté en NUEVO;
    mientras no haya a cuál atribuirlas, las llamadas de EX reciben `503` reintentable.
    """
    filas = conn.execute(
        """SELECT * FROM cuenta_canal WHERE proveedor='whatsapp' AND fase='NUEVO'
        ORDER BY principal DESC, id LIMIT 2"""
    ).fetchall()
    if filas and filas[0]["principal"]:
        return filas[0]
    if len(filas) != 1:
        raise ErrorDominio(
            "ex_cuenta_no_disponible", "No hay número de WhatsApp en NUEVO al que atribuir EX", 503, True
        )
    return filas[0]


def _auditar(conn, ambito: str, accion: str, entidad, datos: dict):
    auditar(conn, {"ambito": ambito, "id": entidad}, ACTOR, accion, datos)


def estado_turno(conn, turno: dict) -> dict:
    """Lo que el paso necesita saber del número, en una sola lectura. El modo y el contexto ya vienen
    en la fila de la conversación del turno: no se consultan aparte."""
    telefono = telefono_de(turno["interlocutor"])
    fila = conn.execute(
        """SELECT
        EXISTS(SELECT 1 FROM atribucion_campana WHERE mensaje_id=ANY(%(mensajes)s)) AS campana,
        ARRAY(SELECT postulacion_ref FROM espera_postulante WHERE ambito=%(ambito)s AND cuenta_id=%(cuenta)s
          AND telefono=%(telefono)s AND caduca_en>now() ORDER BY created_at) AS esperas,
        ARRAY(SELECT postulacion_ref FROM vinculo_postulante WHERE ambito=%(ambito)s AND cuenta_id=%(cuenta)s
          AND telefono=%(telefono)s AND estado='ACTIVO' ORDER BY created_at) AS activos,
        EXISTS(SELECT 1 FROM vinculo_postulante WHERE ambito=%(ambito)s AND cuenta_id=%(cuenta)s
          AND telefono=%(telefono)s AND estado='CERRADO' AND motivo_cierre='PROCESO_TERMINADO'
          AND cerrado_at>now()-%(reciente)s) AS terminado,
        COALESCE((SELECT jsonb_agg(jsonb_build_object('ref',postulacion_ref,'vacante',vacante,
            'tipo',resultado_tipo,'fecha',resultado_fecha,'explicacion',resultado_explicacion)
            ORDER BY resultado_fecha DESC)
          FROM postulacion_ex WHERE ambito=%(ambito)s AND telefono=%(telefono)s AND resultado_tipo IS NOT NULL
          AND consultable_hasta>now() AND cancelado_en IS NULL), '[]'::jsonb) AS resultados""",
        {
            "mensajes": [m["id"] for m in turno["entradas"]],
            "ambito": turno["ambito"],
            "cuenta": turno["cuenta_id"],
            "telefono": telefono,
            "reciente": TERMINADO_RECIENTE,
        },
    ).fetchone()
    resultados = [
        r | {"fecha": datetime.fromisoformat(r["fecha"])}
        for r in (fila["resultados"] or [])
        if r.get("vacante")
    ]
    return {
        "telefono": telefono,
        "campana": fila["campana"],
        "esperas": list(fila["esperas"]),
        "activos": list(fila["activos"]),
        "terminado": fila["terminado"],
        "resultados": resultados,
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
        reabrir_postulacion(conn, ambito, ref)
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
    """En la transacción del ingreso, cada vez que el número entra en `supresion` (también tras un alta de
    la 032 o de la spec 034); una BAJA repetida mientras sigue suprimido no la vuelve a llamar.

    Si el número tiene o tuvo un vínculo (o espera uno, o recibió un recordatorio de invitado), cierra sus
    vínculos (motivo BAJA), revoca sus autorizaciones POSTULACION, borra sus esperas y encola el aviso a EX
    (`baja_ex`), que procesa `BajasEX`. El trabajo conserva el número, como la supresión.
    """
    # Import tardío: la cola depende del almacén, que llama aquí durante el ingreso.
    from renaser_conversacion.workers.cola import ColaIntegracion

    telefono = telefono_de(interlocutor)
    # También quien recibió un recordatorio de invitado (V97 de EX): su BAJA llega a EX, que no le vuelve a
    # escribir por otra invitación, y revoca la autorización del recordatorio si aún no salió.
    tuvo = conn.execute(
        """SELECT EXISTS(SELECT 1 FROM vinculo_postulante WHERE ambito=%(a)s AND telefono=%(t)s)
        OR EXISTS(SELECT 1 FROM espera_postulante WHERE ambito=%(a)s AND telefono=%(t)s)
        OR EXISTS(SELECT 1 FROM recordatorio_ex WHERE ambito=%(a)s AND telefono=%(t)s
          AND estado='ENCOLADO') AS si""",
        {"a": ambito, "t": telefono},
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
    # Spec 014: la BAJA cancela también los avisos finales pendientes y el acceso a sus resultados; un
    # evento posterior de esas postulaciones ya no crea aviso (C-5).
    conn.execute(
        """UPDATE postulacion_ex SET cancelado_en=now(),cancelado_motivo='BAJA',revision=revision+1
        WHERE ambito=%s AND telefono=%s AND cancelado_en IS NULL""",
        (ambito, telefono),
    )
    cancelar_avisos_finales(conn, ambito, "baja", telefono=telefono)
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


def reabrir_postulacion(conn, ambito: str, ref: str) -> None:
    """Spec 034: un vínculo nuevo es un consentimiento nuevo. Levanta la cancelación que dejaron una BAJA o
    una revocación anteriores, para que sus avisos finales vuelvan a salir. `BORRADO_DATOS` no se levanta
    (esa postulación no se vuelve a vincular)."""
    conn.execute(
        """UPDATE postulacion_ex SET cancelado_en=NULL,cancelado_motivo=NULL,revision=revision+1
        WHERE ambito=%s AND postulacion_ref=%s AND cancelado_en IS NOT NULL
        AND cancelado_motivo IS DISTINCT FROM 'BORRADO_DATOS'""",
        (ambito, ref),
    )


def cancelar_avisos_finales(
    conn, ambito: str, motivo: str, ref: str | None = None, telefono: str | None = None
):
    """Los avisos finales que aún no salieron no salen: se revoca su autorización (de ese aviso), el
    envío pendiente se rechaza y el evento queda OMITIDO con el motivo. Un envío ya despachado no se
    toca (no se presenta como entregado ni como omitido: lo dice su acuse)."""
    filtro, valor = ("postulacion_ref=%s", ref) if ref is not None else ("telefono=%s", telefono)
    eventos = conn.execute(
        f"""SELECT id,envio_id,autorizacion_id FROM evento_resultado_ex
        WHERE ambito=%s AND {filtro} AND estado='ENCOLADO' FOR UPDATE""",  # noqa: S608
        (ambito, valor),
    ).fetchall()
    for e in eventos:
        if e["autorizacion_id"]:
            conn.execute(
                """UPDATE autorizacion_envio SET estado='REVOCADA',revision=revision+1
                WHERE id=%s AND estado='VIGENTE'""",
                (e["autorizacion_id"],),
            )
        envio = conn.execute(
            """UPDATE envio SET estado='RECHAZADO',motivo=coalesce(motivo,%s),revision=revision+1
            WHERE id=%s AND estado='PENDIENTE' RETURNING id""",
            (motivo, e["envio_id"]),
        ).fetchone()
        estado = conn.execute("SELECT estado FROM envio WHERE id=%s", (e["envio_id"],)).fetchone()
        if envio or (estado and estado["estado"] == "RECHAZADO"):
            conn.execute(
                """UPDATE evento_resultado_ex SET estado='OMITIDO',motivo=%s,revision=revision+1
                WHERE id=%s""",
                (motivo, e["id"]),
            )


def _texto_final(body: EventoResultadoEX) -> str:
    if body.tipo == "CONVOCATORIA_CERRADA":
        return chat.aviso_final(body.tipo, body.vacante, body.convocatoria.cerradaEn, None, False)
    r = body.resultado
    return chat.aviso_final(r.tipo, body.vacante, r.fecha, r.explicacion, r.esCorreccion)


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

    def vincular(self, body: VinculacionEX) -> tuple[list[str], bool]:
        """Spec 034: vincula sin mensaje las postulaciones de un número. Devuelve las del cuerpo que quedan
        con vínculo activo y si en esta llamada se encoló `avisos_activados` (spec 045). Idempotente por
        teléfono y postulación.

        - Spec 045: si el número nunca escribió al bot, el bot crea su identidad y su conversación
          (`iniciada_por='EX'`, de postulante) y la primera vez que lo vincula encola `avisos_activados`,
          también con `NUEVA_POSTULACION`: es lo primero que le llega.
        - `NUEVA_POSTULACION` con el número de baja: `409 SUPRIMIDO`, sin cambios.
        - `ACTIVACION`: levanta la baja (`PORTAL_EX`), vincula y encola `avisos_activados` (texto con la
          ventana abierta), como mucho una en 24 h.
        Una postulación con su vínculo cerrado por `PROCESO_TERMINADO` o `BORRADO_DATOS` no se reabre."""
        interlocutor = interlocutor_de(body.telefono)
        with self.almacen.conexion() as conn:
            cuenta = cuenta_ex(conn)
            ambito = cuenta["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor)
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta["id"],)
            ).fetchone()
            suprimido = bool(
                conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
                ).fetchone()
            )
            if suprimido and body.motivo == "NUEVA_POSTULACION":
                raise ErrorDominio("SUPRIMIDO", "Ese número está dado de baja", 409)
            refs = list(dict.fromkeys(p.postulacionRef for p in body.postulaciones))
            ignoradas = [ref for ref in refs if self._no_se_reabre(conn, ambito, ref)]
            # Si ninguna se puede vincular, a un número sin conversación no se le crea una vacía.
            c = self._conversacion_del_numero(conn, cuenta, interlocutor, crear=len(ignoradas) < len(refs))
            if c is None:
                _auditar(
                    conn,
                    ambito,
                    "ex:vinculacion",
                    "sin_conversacion",
                    {"motivo": body.motivo, "vinculadas": [], "ignoradas": ignoradas, "creada": False},
                )
                return [], False
            # Nunca habló con el bot (sin mensajes suyos). Vinculado, es de un postulante, no un lead.
            nunca_escribio = c["ultima_entrada"] is None
            if nunca_escribio and not c["postulante"]:
                c = conn.execute(
                    """UPDATE conversacion SET postulante=true,revision=revision+1 WHERE id=%s
                    RETURNING *""",
                    (c["id"],),
                ).fetchone() | {"interlocutor": interlocutor}
            # Contestó a la invitación de EX (pase `invitacion_ex`) y ahora postula: vuelve al bot, para que
            # la confirmación y los avisos salgan (si no, `atencion_humana`).
            from renaser_conversacion.dominio.recordatorios_ex import devolver_al_bot_si_postula

            devuelta = devolver_al_bot_si_postula(conn, c["id"], postula=True)
            if devuelta:
                c = {**c, **devuelta}
            alta = body.motivo == "ACTIVACION" and levantar_baja(
                conn, ambito, interlocutor, "PORTAL_EX", ACTOR
            )
            visto = self._dar_por_visto_lo_de_la_baja(conn, c) if alta else None
            if visto:
                # Lo que sigue (vínculos, confirmación) escribe con la revisión nueva de la conversación.
                c = {**c, **visto}
            sin_contestar = visto is not None
            vinculadas, creadas, autorizacion = [], [], None
            for ref in refs:
                if ref in ignoradas:
                    continue
                activo = conn.execute(
                    """SELECT autorizacion_id FROM vinculo_postulante WHERE ambito=%s AND telefono=%s
                    AND postulacion_ref=%s AND estado='ACTIVO'""",
                    (ambito, body.telefono, ref),
                ).fetchone()
                autorizacion_id = (
                    activo["autorizacion_id"] if activo else self._crear_vinculo(conn, cuenta, c, body, ref)
                )
                if not activo:
                    creadas.append(ref)
                autorizacion = autorizacion or autorizacion_id
                vinculadas.append(ref)
            # La primera vez que el bot vincula un número con el que nunca habló, lo primero que le llega es
            # `avisos_activados`, también con NUEVA_POSTULACION (spec 045).
            confirmar = body.motivo == "ACTIVACION" or (nunca_escribio and not confirmada(conn, c["id"]))
            confirmacion = (
                self._confirmar_activacion(conn, cuenta, c, body.nombre, autorizacion) if confirmar else None
            )
            _auditar(
                conn,
                ambito,
                "ex:vinculacion",
                c["id"],
                {
                    "motivo": body.motivo,
                    "alta": alta,
                    "sin_contestar_de_la_baja": sin_contestar,
                    "vinculadas": vinculadas,
                    "creadas": creadas,
                    "ignoradas": ignoradas,
                    "consentimiento_version": body.consentimiento.version,
                    "confirmacion": confirmacion,
                    "iniciada_por": c["iniciada_por"],
                    "nunca_escribio": nunca_escribio,
                },
            )
        return vinculadas, bool(confirmacion and confirmacion["estado"] == "PENDIENTE")

    @staticmethod
    def _no_se_reabre(conn, ambito: str, ref: str) -> bool:
        """La postulación terminó (`PROCESO_TERMINADO`) o EX borró sus datos: una vinculación no la reabre."""
        return bool(
            conn.execute(
                """SELECT 1 FROM vinculo_postulante WHERE ambito=%(a)s AND postulacion_ref=%(r)s
                AND motivo_cierre=ANY(%(m)s)
                UNION ALL SELECT 1 FROM postulacion_ex WHERE ambito=%(a)s AND postulacion_ref=%(r)s
                AND cancelado_motivo='BORRADO_DATOS'""",
                {"a": ambito, "r": ref, "m": list(NO_SE_REABREN)},
            ).fetchone()
        )

    @staticmethod
    def _conversacion_del_numero(conn, cuenta: dict, interlocutor: str, crear: bool = True) -> dict | None:
        """La conversación del número con la cuenta de EX, bloqueada. Si no existe (nunca escribió al bot),
        la crea con su identidad, marcada como iniciada por el bot desde EX (spec 045). Dos vinculaciones a la
        vez comparten el lock del sujeto y los ON CONFLICT dejan una identidad y una conversación. Con
        `crear=False` solo la busca."""
        if not crear:
            return conn.execute(
                """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE c.ambito=%s AND c.cuenta_id=%s AND i.interlocutor=%s FOR UPDATE OF c""",
                (cuenta["ambito"], cuenta["id"], interlocutor),
            ).fetchone()
        conn.execute(
            """INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor)
            VALUES(%s,%s,%s,%s) ON CONFLICT(ambito,cuenta_id,interlocutor) DO NOTHING""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], interlocutor),
        )
        identidad = conn.execute(
            "SELECT id FROM identidad_canal WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s",
            (cuenta["ambito"], cuenta["id"], interlocutor),
        ).fetchone()
        conn.execute(
            """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id,postulante,iniciada_por)
            VALUES(%s,%s,%s,%s,true,'EX') ON CONFLICT(ambito,cuenta_id,identidad_id) DO NOTHING""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], identidad["id"]),
        )
        return conn.execute(
            """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE c.identidad_id=%s FOR UPDATE OF c""",
            (identidad["id"],),
        ).fetchone()

    @staticmethod
    def _dar_por_visto_lo_de_la_baja(conn, c: dict) -> dict | None:
        """Lo que la persona escribió estando de baja nunca se contestó, y encender los avisos en el portal no
        es un mensaje suyo: se da por visto. Si no, al levantar la baja el bot abriría un turno con un mensaje
        de días atrás, la IA podía pasarlo a una persona del equipo y esa atención callaba la confirmación
        (`atencion_humana`). Pasó el 02/12/2026 con un «quiero mi entrada» de nueve días antes. Devuelve la
        conversación actualizada, o None si no había nada sin contestar."""
        if c["ultima_entrada_secuencia"] <= c["procesada_hasta"] or c["worker_token"]:
            return None
        return conn.execute(
            """UPDATE conversacion SET procesada_hasta=ultima_entrada_secuencia,revision=revision+1
            WHERE id=%s RETURNING *""",
            (c["id"],),
        ).fetchone()

    def _crear_vinculo(self, conn, cuenta: dict, c: dict, body: VinculacionEX, ref: str):
        """El vínculo ACTIVO y su autorización POSTULACION, con el consentimiento del portal de evidencia."""
        consentimiento = body.consentimiento
        evidencia = {
            "texto": consentimiento.texto,
            "version": consentimiento.version,
            "aceptadoEn": consentimiento.aceptadoEn.isoformat(),
            "origen": "EX",
            "tipo": "WHATSAPP",
            "postulacionRef": ref,
            "via": "PORTAL",
            "motivo": body.motivo,
        }
        autorizacion_id, vinculo_id = nuevo_id(), nuevo_id()
        conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until) VALUES(%s,%s,%s,%s,'POSTULACION',%s,%s)""",
            (
                autorizacion_id,
                c["ambito"],
                cuenta["id"],
                c["interlocutor"],
                Jsonb(evidencia),
                ahora() + VIGENCIA_AUTORIZACION,
            ),
        )
        conn.execute(
            """INSERT INTO vinculo_postulante(id,ambito,cuenta_id,conversacion_id,autorizacion_id,telefono,
            postulacion_ref,wamid) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                vinculo_id,
                c["ambito"],
                cuenta["id"],
                c["id"],
                autorizacion_id,
                body.telefono,
                ref,
                WAMID_PORTAL.format(motivo=body.motivo),
            ),
        )
        reabrir_postulacion(conn, c["ambito"], ref)
        _auditar(
            conn,
            c["ambito"],
            "ex:vinculo_creado",
            c["id"],
            {
                "vinculo_id": str(vinculo_id),
                "autorizacion_id": str(autorizacion_id),
                "postulacionRef": ref,
                "motivo": body.motivo,
            },
        )
        return autorizacion_id

    def _confirmar_activacion(self, conn, cuenta: dict, c: dict, nombre: str, autorizacion_id):
        """`avisos_activados` o, con la ventana abierta, su texto. No otra en 24 h. Devuelve qué pasó, para
        la auditoría: `{estado, motivo, envio_id}`."""
        if autorizacion_id is None:
            return {"estado": "OMITIDA", "motivo": "sin_vinculo"}
        if conn.execute(
            """SELECT 1 FROM envio WHERE conversacion_id=%s AND idempotency_key LIKE 'exa:%%'
            AND estado<>'RECHAZADO' AND created_at>now()-%s""",
            (c["id"], VENTANA),
        ).fetchone():
            return {"estado": "OMITIDA", "motivo": "ya_confirmada"}
        momento = ahora()
        cierre = c["ultima_entrada"] + VENTANA if c["ultima_entrada"] else None
        plantilla = None
        if cierre is not None and cierre - momento >= MARGEN_VENTANA:
            contenido, valid_until = (
                {"type": "text", "body": TEXTO_ACTIVACION.format(nombre=nombre)},
                cierre,
            )
        else:
            contenido = {
                "type": "template",
                "name": PLANTILLAS["ACTIVACION"],
                "language": "es",
                "variables": {"1": nombre},
            }
            valid_until = momento + VENTANA
            plantilla = conn.execute(
                """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s
                AND nombre=%s AND idioma='es' FOR SHARE""",
                (cuenta["ambito"], cuenta["id"], PLANTILLAS["ACTIVACION"]),
            ).fetchone()
            if not plantilla or plantilla["estado"] != "APROBADA" or plantilla["valid_until"] <= momento:
                # La activación vale igual; solo no sale la confirmación.
                return {"estado": "OMITIDA", "motivo": "plantilla_no_aprobada"}
        aut = conn.execute(
            "SELECT * FROM autorizacion_envio WHERE id=%s FOR SHARE", (autorizacion_id,)
        ).fetchone()
        clave = f"exa:{nuevo_id()}"
        envio = self._crear_envio(
            conn,
            cuenta,
            c,
            aut,
            contenido,
            valid_until,
            plantilla,
            clave,
            digest(contenido),
            {"activacion": True},
        )
        return {"estado": envio["estado"], "motivo": envio["motivo"], "envio_id": str(envio["id"])}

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
            if motivo is None and not self._confirmar_antes_del_aviso(conn, cuenta, vinculo, body.nombre):
                motivo = "sin_confirmacion"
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

    def _confirmar_antes_del_aviso(self, conn, cuenta: dict, vinculo: dict, nombre: str) -> bool:
        """Spec 045: a un número que nunca escribió al bot ningún aviso le llega antes de `avisos_activados`.
        Si no tiene una confirmación que salió o va a salir, se intenta encolar ahora (va primero: el
        despachador no saca un aviso de EX mientras su confirmación espera). Devuelve si el aviso puede
        encolarse; si la confirmación no puede salir (plantilla no aprobada), el aviso queda OMITIDO."""
        c = self._conversacion(conn, vinculo["conversacion_id"])
        if c["ultima_entrada"] is not None or confirmada(conn, c["id"]):
            return True
        resultado = self._confirmar_activacion(conn, cuenta, c, nombre, vinculo["autorizacion_id"])
        _auditar(conn, c["ambito"], "ex:confirmacion_antes_del_aviso", c["id"], resultado)
        return resultado["estado"] in CONFIRMACION_VIVA

    def _encolar(self, conn, cuenta: dict, vinculo: dict, body: AvisoEX, huella: str) -> dict:
        """Molde de `EnviosCRM.solicitar`: mensaje saliente, envío POSTULACION y política común."""
        c = self._conversacion(conn, vinculo["conversacion_id"])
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
        return self._crear_envio(
            conn,
            cuenta,
            c,
            aut,
            contenido,
            valid_until,
            plantilla,
            f"ex:{body.avisoId}",
            huella,
            {"aviso_id": str(body.avisoId)},
        )

    @staticmethod
    def _conversacion(conn, conversacion_id) -> dict:
        return conn.execute(
            """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE c.id=%s FOR UPDATE OF c""",
            (conversacion_id,),
        ).fetchone()

    def _crear_envio(
        self, conn, cuenta, c, aut, contenido, valid_until, plantilla, clave, huella, registro
    ) -> dict:
        """El mensaje saliente y el envío POSTULACION, juzgados por la política común. Lo despacha la cola
        de envíos de siempre (topes, pausa, atención humana): no hay un segundo despachador."""
        momento = ahora()
        enviados = conn.execute(
            """SELECT count(*) AS n FROM envio WHERE conversacion_id=%s
            AND estado IN ('PENDIENTE','DESPACHANDO','ACEPTADO','INCIERTO') AND origen<>'MANUAL'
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
        # el aviso. Un turno en curso sí se descarta y se repite, como con cualquier mensaje nuevo. El
        # modo flujo normal y el trámite de eventos no cambian (spec 014, punto 24).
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
                        clave,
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
            raise ErrorDominio("aviso_distinto", "Ese aviso ya llegó con otro contenido", 409) from None
        auditar(
            conn,
            c,
            ACTOR,
            "envio:postulacion",
            {
                "envio_id": str(envio_id),
                **registro,
                "contenido": contenido["type"],
                "estado": estado,
                "decision_politica": razon or "despacharia",
            },
        )
        return row

    def revocar(self, body: RevocacionEX) -> None:
        """Cierra el vínculo de esa postulación, revoca su autorización y borra la espera. Siempre 204.

        Spec 014 (C-7): `PROCESO_TERMINADO` cierra lo que falte y no cancela el aviso final pendiente;
        las demás revocaciones sí lo cancelan, aunque ya esté encolado, y retiran el acceso al resultado.
        La cancelación queda guardada: prevalece aunque el evento llegue después."""
        with self.almacen.conexion() as conn:
            cuenta = cuenta_ex(conn)
            ambito = cuenta["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor_de(body.telefono))
            if body.motivo in CANCELAN_AVISO_FINAL:
                conn.execute(
                    """INSERT INTO postulacion_ex(id,ambito,cuenta_id,telefono,postulacion_ref,cancelado_en,
                    cancelado_motivo) VALUES(%s,%s,%s,%s,%s,now(),%s)
                    ON CONFLICT(ambito,postulacion_ref) DO UPDATE SET
                    cancelado_en=coalesce(postulacion_ex.cancelado_en,now()),
                    cancelado_motivo=coalesce(postulacion_ex.cancelado_motivo,EXCLUDED.cancelado_motivo),
                    revision=postulacion_ex.revision+1""",
                    (nuevo_id(), ambito, cuenta["id"], body.telefono, body.postulacionRef, body.motivo),
                )
                cancelar_avisos_finales(conn, ambito, "revocacion", ref=body.postulacionRef)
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
                for tabla in ("postulacion_ex", "evento_resultado_ex"):
                    borrados[tabla] = conn.execute(
                        f"""UPDATE {tabla} SET telefono=NULL,revision=revision+1
                        WHERE ambito=%s AND postulacion_ref=%s AND telefono IS NOT NULL""",  # noqa: S608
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

    def resultado(self, body: EventoResultadoEX) -> UUID:
        """C-5: recibe un evento final de EX en UNA transacción. Registra el hecho (idempotente por
        `eventoId`), guarda el resultado consultable o el cierre de convocatoria solo si su revisión es
        mayor que la guardada, cierra el vínculo si `cierraVinculo` y crea, como mucho, un aviso.

        El aviso sale solo con `aviso.autorizado`, sin caducar, sin BAJA ni supresión y sin una
        revocación de esa postulación (llegue antes o después). Dentro de la ventana de 24 h (con 1 h de
        margen) va como texto; fuera queda OMITIDO `sin_plantilla`: las plantillas son de otra spec."""
        huella = digest(body.model_dump(mode="json"))
        interlocutor = interlocutor_de(body.telefono)
        with self.almacen.conexion() as conn:
            cuenta = cuenta_ex(conn)
            ambito = cuenta["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor)
            previo = conn.execute(
                "SELECT huella FROM evento_resultado_ex WHERE evento_id=%s", (body.eventoId,)
            ).fetchone()
            if previo:
                if previo["huella"] != huella:
                    raise ErrorDominio("evento_distinto", "Ese eventoId ya llegó con otro contenido", 409)
                return body.eventoId
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuenta["id"],)
            ).fetchone()
            vinculos = conn.execute(
                """SELECT * FROM vinculo_postulante WHERE ambito=%s AND telefono=%s AND postulacion_ref=%s
                ORDER BY created_at DESC""",
                (ambito, body.telefono, body.postulacionRef),
            ).fetchall()
            activo = next((v for v in vinculos if v["estado"] == "ACTIVO"), None)
            terminado = next((v for v in vinculos if v["motivo_cierre"] == "PROCESO_TERMINADO"), None)
            fila = conn.execute(
                "SELECT * FROM postulacion_ex WHERE ambito=%s AND postulacion_ref=%s FOR UPDATE",
                (ambito, body.postulacionRef),
            ).fetchone()
            if fila is None and vinculos:
                fila = conn.execute(
                    """INSERT INTO postulacion_ex(id,ambito,cuenta_id,telefono,postulacion_ref,vacante)
                    VALUES(%s,%s,%s,%s,%s,%s) RETURNING *""",
                    (nuevo_id(), ambito, cuenta["id"], body.telefono, body.postulacionRef, body.vacante),
                ).fetchone()
            vigente = self._guardar_hecho(conn, fila, body) if fila is not None else False
            if body.cierraVinculo and activo:
                self._cerrar_vinculo(conn, ambito, activo, body)
            suprimido = conn.execute(
                "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
            ).fetchone()
            # Solo cuenta el último vínculo: uno cerrado antes de volver a activar los avisos ya no manda.
            revocado = (fila is not None and fila["cancelado_en"] is not None) or bool(
                vinculos and vinculos[0]["motivo_cierre"] in (*CANCELAN_AVISO_FINAL, "BAJA")
            )
            vinculo = activo if body.tipo == "CONVOCATORIA_CERRADA" else activo or terminado
            hoy = conn.execute(
                f"""SELECT (SELECT count(*) FROM aviso_ex WHERE ambito=%(a)s AND postulacion_ref=%(r)s
                AND estado='ENCOLADO' AND created_at>=({INICIO_DIA_LIMA}))
                + (SELECT count(*) FROM evento_resultado_ex WHERE ambito=%(a)s AND postulacion_ref=%(r)s
                AND estado='ENCOLADO' AND created_at>=({INICIO_DIA_LIMA})) AS n""",  # noqa: S608
                {"a": ambito, "r": body.postulacionRef},
            ).fetchone()["n"]
            motivo = (
                "sin_vinculo"
                if fila is None
                else "revision_anterior"
                if not vigente
                else "resultado_final_vigente"
                if body.tipo == "CONVOCATORIA_CERRADA" and fila["resultado_tipo"]
                else "no_autorizado"
                if not body.aviso.autorizado
                else "autorizacion_caducada"
                if body.aviso.caducaEn <= ahora()
                else "baja"
                if suprimido
                else "revocado"
                if revocado
                else "sin_vinculo"
                if vinculo is None
                else "tope_diario"
                if hoy >= TOPE_DIARIO
                else None
            )
            envio = autorizacion = conversacion_id = None
            if vinculo is not None:
                conversacion_id = vinculo["conversacion_id"]
            if motivo is None:
                c = self._conversacion(conn, vinculo["conversacion_id"])
                cierre = c["ultima_entrada"] + VENTANA if c["ultima_entrada"] else None
                if cierre is None or cierre - ahora() < MARGEN_VENTANA:
                    motivo = "sin_plantilla"
                else:
                    autorizacion = self._autorizacion_final(conn, cuenta, c, vinculo, body)
                    contenido = {"type": "text", "body": _texto_final(body)}
                    try:
                        envio = self._crear_envio(
                            conn,
                            cuenta,
                            c,
                            autorizacion,
                            contenido,
                            min(cierre, body.aviso.caducaEn),
                            None,
                            f"exr:{body.eventoId}",
                            huella,
                            {"evento_id": str(body.eventoId)},
                        )
                    except ErrorDominio:
                        raise ErrorDominio(
                            "evento_distinto", "Ese eventoId ya llegó con otro contenido", 409
                        ) from None
            try:
                with conn.transaction():
                    registro = conn.execute(
                        """INSERT INTO evento_resultado_ex(id,ambito,cuenta_id,evento_id,huella,tipo,telefono,
                        postulacion_ref,revision_ex,ocurrido_en,estado,motivo,conversacion_id,envio_id,
                        autorizacion_id) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) RETURNING id""",
                        (
                            nuevo_id(),
                            ambito,
                            cuenta["id"],
                            body.eventoId,
                            huella,
                            body.tipo,
                            body.telefono,
                            body.postulacionRef,
                            (body.resultado or body.convocatoria).revision,
                            body.ocurridoEn,
                            "OMITIDO" if motivo else "ENCOLADO",
                            motivo,
                            conversacion_id,
                            envio["id"] if envio else None,
                            autorizacion["id"] if autorizacion else None,
                        ),
                    ).fetchone()
            except errors.UniqueViolation:
                raise ErrorDominio(
                    "evento_distinto", "Ese eventoId ya llegó con otro contenido", 409
                ) from None
            _auditar(
                conn,
                ambito,
                "ex:resultado",
                registro["id"],
                {
                    "evento_id": str(body.eventoId),
                    "postulacionRef": body.postulacionRef,
                    "tipo": body.tipo,
                    "resultado": body.resultado.tipo if body.resultado else None,
                    "revision": (body.resultado or body.convocatoria).revision,
                    "vigente": vigente,
                    "estado": "OMITIDO" if motivo else "ENCOLADO",
                    "motivo": motivo,
                    "envio_id": str(envio["id"]) if envio else None,
                    "envio_estado": envio["estado"] if envio else None,
                },
            )
        return body.eventoId

    @staticmethod
    def _guardar_hecho(conn, fila: dict, body: EventoResultadoEX) -> bool:
        """El resultado (o el cierre de convocatoria) solo reemplaza al guardado si su revisión es mayor:
        un evento antiguo o repetido no vuelve atrás. Las dos revisiones se comparan por separado."""
        if body.tipo == "RESULTADO":
            r = body.resultado
            if fila["resultado_revision"] is not None and r.revision <= fila["resultado_revision"]:
                return False
            conn.execute(
                """UPDATE postulacion_ex SET vacante=%s,resultado_tipo=%s,resultado_fecha=%s,
                resultado_revision=%s,resultado_explicacion=%s,resultado_correccion=%s,consultable_hasta=%s,
                revision=revision+1 WHERE id=%s""",
                (
                    body.vacante,
                    r.tipo,
                    r.fecha,
                    r.revision,
                    r.explicacion,
                    r.esCorreccion,
                    r.consultableHasta,
                    fila["id"],
                ),
            )
            return True
        cv = body.convocatoria
        if fila["convocatoria_revision"] is not None and cv.revision <= fila["convocatoria_revision"]:
            return False
        conn.execute(
            """UPDATE postulacion_ex SET vacante=%s,convocatoria_cerrada_en=%s,convocatoria_revision=%s,
            revision=revision+1 WHERE id=%s""",
            (body.vacante, cv.cerradaEn, cv.revision, fila["id"]),
        )
        return True

    @staticmethod
    def _cerrar_vinculo(conn, ambito: str, vinculo: dict, body: EventoResultadoEX) -> None:
        """Como una revocación PROCESO_TERMINADO: el vínculo se cierra y su autorización se revoca. El aviso
        final usa otra autorización, limitada a ese evento (C-6)."""
        conn.execute(
            """UPDATE vinculo_postulante SET estado='CERRADO',cerrado_at=now(),
            motivo_cierre='PROCESO_TERMINADO',revision=revision+1 WHERE id=%s AND estado='ACTIVO'""",
            (vinculo["id"],),
        )
        conn.execute(
            """UPDATE autorizacion_envio SET estado='REVOCADA',revision=revision+1
            WHERE id=%s AND estado='VIGENTE'""",
            (vinculo["autorizacion_id"],),
        )
        _auditar(
            conn,
            ambito,
            "ex:vinculo_cerrado",
            vinculo["conversacion_id"],
            {
                "vinculo_id": str(vinculo["id"]),
                "postulacionRef": body.postulacionRef,
                "motivo": "PROCESO_TERMINADO",
                "evento_id": str(body.eventoId),
            },
        )

    @staticmethod
    def _autorizacion_final(conn, cuenta: dict, c: dict, vinculo: dict, body: EventoResultadoEX) -> dict:
        """C-6: una autorización POSTULACION solo para este aviso, hasta `caducaEn` (≤ 24 h desde el hecho).
        Su evidencia es el consentimiento del vínculo y el evento de EX; no reactiva la del vínculo."""
        original = conn.execute(
            "SELECT evidencia FROM autorizacion_envio WHERE id=%s", (vinculo["autorizacion_id"],)
        ).fetchone()
        base = dict(original["evidencia"]) if original else {}
        evidencia = {k: base[k] for k in ("texto", "version", "aceptadoEn", "tipo") if base.get(k)} | {
            "origen": "EX",
            "postulacionRef": body.postulacionRef,
            "eventoId": str(body.eventoId),
            "alcance": "AVISO_FINAL",
            "autorizacionVinculo": str(vinculo["autorizacion_id"]),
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
                body.aviso.caducaEn,
            ),
        ).fetchone()

    def purgar_esperas(self, limite: int = 500) -> int:
        """Mantenimiento del worker: las esperas caducadas no cuentan y se borran."""
        with self.almacen.conexion() as conn:
            return conn.execute(
                """DELETE FROM espera_postulante WHERE id IN (SELECT id FROM espera_postulante
                WHERE caduca_en<=now() ORDER BY caduca_en LIMIT %s FOR UPDATE SKIP LOCKED)""",
                (limite,),
            ).rowcount
