"""Eliminación por sujeto y retención configurada (T051, FR-030).

`eliminar_sujeto` borra, en una sola transacción y bajo el lock del sujeto, todo lo que el servicio
guarda de una persona en un ámbito: conversaciones, mensajes, adjuntos (fila y archivo privado),
observaciones, capturas pendientes, solicitudes comerciales, envíos y acuses, tareas, comandos,
ejecuciones de IA, autorizaciones de envío y lo de EX (anuncios, vínculos, avisos, resultados y eventos
finales). Deja un
tombstone mínimo (hash del sujeto, fecha y sistemas pendientes de propagar) para que un evento
anterior —un reintento del webhook, una importación de historial— no vuelva a crear lo eliminado.

Se conserva a propósito:
- la BAJA (`supresion`): sin ella se le podría volver a escribir a quien pidió no recibir mensajes;
- la auditoría, que es de sólo inserción y guarda IDs, no contenido de la conversación.

`purgar_retencion` aplica `retencion_historial_dias` a conversaciones sin actividad en ese plazo,
sin tombstone (no es una solicitud de la persona). Sin configuración no hace nada.
"""

import hashlib
from datetime import timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.envio_dudoso import frena
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto


def hash_sujeto(ambito: str, interlocutor: str) -> str:
    return hashlib.sha256(f"{ambito}:{interlocutor}".encode()).hexdigest()


def _borrar_conversaciones(conn, ids: list) -> tuple[dict, list[str]]:
    """Borra en orden de dependencias; una tabla nueva que referencie conversacion hace fallar
    el DELETE final y la transacción entera: nunca queda un borrado a medias."""
    if not ids:
        return {}, []
    claves = [
        r["clave_privada"]
        for r in conn.execute(
            """SELECT m.clave_privada FROM medio m JOIN mensaje x ON x.id=m.mensaje_id
            WHERE x.conversacion_id=ANY(%s) AND m.clave_privada IS NOT NULL""",
            (ids,),
        ).fetchall()
    ]
    proveedores = [
        r["provider_id"]
        for r in conn.execute(
            "SELECT cuenta_id::text||':'||provider_id AS provider_id FROM envio "
            "WHERE conversacion_id=ANY(%s) AND provider_id IS NOT NULL",
            (ids,),
        ).fetchall()
    ]
    texto_ids = [str(i) for i in ids]
    conteos = {}
    sentencias = [
        ("medio_saliente", "DELETE FROM medio_saliente WHERE conversacion_id=ANY(%(ids)s)"),
        (
            "comando_seguimiento",
            "DELETE FROM comando_seguimiento WHERE tarea_id IN "
            "(SELECT id FROM tarea_seguimiento WHERE conversacion_id=ANY(%(ids)s))",
        ),
        ("tarea_seguimiento", "DELETE FROM tarea_seguimiento WHERE conversacion_id=ANY(%(ids)s)"),
        ("comando_atencion", "DELETE FROM comando_atencion WHERE conversacion_id=ANY(%(ids)s)"),
        ("ejecucion_ia", "DELETE FROM ejecucion_ia WHERE conversacion_id=ANY(%(ids)s)"),
        # Spec 042: pase, alertas y capturas de pago son datos de la persona (la imagen sale con `medio`).
        (
            "alerta_pase",
            "DELETE FROM alerta_pase WHERE pase_id IN "
            "(SELECT id FROM pase_humano WHERE conversacion_id=ANY(%(ids)s))",
        ),
        ("pase_humano", "DELETE FROM pase_humano WHERE conversacion_id=ANY(%(ids)s)"),
        ("pago_captura_revision", "DELETE FROM pago_captura_revision WHERE conversacion_id=ANY(%(ids)s)"),
        ("observacion", "DELETE FROM observacion WHERE conversacion_id=ANY(%(ids)s)"),
        ("atribucion_campana", "DELETE FROM atribucion_campana WHERE conversacion_id=ANY(%(ids)s)"),
        ("flujo_respuesta", "DELETE FROM flujo_respuesta WHERE conversacion_id=ANY(%(ids)s)"),
        # Spec 026: los ofrecimientos de la landing referencian la conversación y sus mensajes.
        ("interes_respuesta", "DELETE FROM interes_respuesta WHERE conversacion_id=ANY(%(ids)s)"),
        ("oferta_interes", "DELETE FROM oferta_interes WHERE conversacion_id=ANY(%(ids)s)"),
        (
            "trabajo_integracion",
            "DELETE FROM trabajo_integracion WHERE payload->'subject_ref'->>'conversation_id'=ANY(%(txt)s)",
        ),
        ("solicitud_negocio", "DELETE FROM solicitud_negocio WHERE conversacion_id=ANY(%(ids)s)"),
        # Postulantes de EX (spec 007): el aviso referencia su envío y el vínculo, la conversación y
        # su autorización. Los trabajos baja_ex conservan el número, como la supresión.
        (
            "aviso_ex",
            "DELETE FROM aviso_ex WHERE conversacion_id=ANY(%(ids)s) "
            "OR envio_id IN (SELECT id FROM envio WHERE conversacion_id=ANY(%(ids)s))",
        ),
        # Spec 014: los eventos finales de EX referencian su envío y la conversación.
        (
            "evento_resultado_ex",
            "DELETE FROM evento_resultado_ex WHERE conversacion_id=ANY(%(ids)s) "
            "OR envio_id IN (SELECT id FROM envio WHERE conversacion_id=ANY(%(ids)s))",
        ),
        # V97 de EX: el recordatorio a un invitado referencia su envío y la conversación.
        (
            "recordatorio_ex",
            "DELETE FROM recordatorio_ex WHERE conversacion_id=ANY(%(ids)s) "
            "OR envio_id IN (SELECT id FROM envio WHERE conversacion_id=ANY(%(ids)s))",
        ),
        ("vinculo_postulante", "DELETE FROM vinculo_postulante WHERE conversacion_id=ANY(%(ids)s)"),
        ("acuse", "DELETE FROM acuse WHERE cuenta_id::text||':'||provider_id=ANY(%(prov)s)"),
        ("envio", "DELETE FROM envio WHERE conversacion_id=ANY(%(ids)s)"),
        (
            "inbox",
            "DELETE FROM inbox WHERE mensaje_id IN "
            "(SELECT id FROM mensaje WHERE conversacion_id=ANY(%(ids)s))",
        ),
        (
            "medio",
            "DELETE FROM medio WHERE mensaje_id IN "
            "(SELECT id FROM mensaje WHERE conversacion_id=ANY(%(ids)s))",
        ),
        ("mensaje", "DELETE FROM mensaje WHERE conversacion_id=ANY(%(ids)s)"),
        ("conversacion", "DELETE FROM conversacion WHERE id=ANY(%(ids)s)"),
    ]
    for tabla, sentencia in sentencias:
        conteos[tabla] = conn.execute(sentencia, {"ids": ids, "txt": texto_ids, "prov": proveedores}).rowcount
    return conteos, claves


class Retencion:
    def __init__(self, almacen, privado=None, sistemas_externos: tuple[str, ...] = ("crm",)):
        self.almacen, self.privado, self.sistemas = almacen, privado, sistemas_externos

    def eliminar_sujeto(self, ambito: str, interlocutor: str, actor: str) -> dict:
        sujeto = hash_sujeto(ambito, interlocutor)
        with self.almacen.conexion() as conn:
            bloquear_sujeto(conn, ambito, interlocutor)
            identidades = [
                r["id"]
                for r in conn.execute(
                    "SELECT id FROM identidad_canal WHERE ambito=%s AND interlocutor=%s FOR UPDATE",
                    (ambito, interlocutor),
                ).fetchall()
            ]
            conversaciones = [
                r["id"]
                for r in conn.execute(
                    "SELECT id FROM conversacion WHERE identidad_id=ANY(%s) FOR UPDATE", (identidades,)
                ).fetchall()
            ]
            en_vuelo = conn.execute(
                "SELECT count(*) AS n FROM envio WHERE conversacion_id=ANY(%s) AND estado='DESPACHANDO'",
                (conversaciones,),
            ).fetchone()["n"]
            if en_vuelo:
                # Borrar un envío a medio despachar perdería su conciliación: se reintenta luego.
                raise ErrorDominio(
                    "envio_en_vuelo", "Hay un envío en curso; reintentar en unos segundos", 409, True
                )
            conteos, claves = _borrar_conversaciones(conn, conversaciones)
            # Lo de EX que no cuelga de una conversación: anuncios y avisos omitidos de ese número.
            telefono = "+" + interlocutor
            conteos["espera_postulante"] = conn.execute(
                "DELETE FROM espera_postulante WHERE ambito=%s AND telefono=%s", (ambito, telefono)
            ).rowcount
            conteos["aviso_ex"] = (
                conteos.get("aviso_ex", 0)
                + conn.execute(
                    "DELETE FROM aviso_ex WHERE ambito=%s AND telefono=%s", (ambito, telefono)
                ).rowcount
            )
            # Spec 014: el resultado consultable y los eventos finales de ese número; V97: sus recordatorios.
            for tabla in ("evento_resultado_ex", "postulacion_ex", "recordatorio_ex"):
                conteos[tabla] = (
                    conteos.get(tabla, 0)
                    + conn.execute(
                        f"DELETE FROM {tabla} WHERE ambito=%s AND telefono=%s",  # noqa: S608
                        (ambito, telefono),
                    ).rowcount
                )
            conteos["autorizacion_envio"] = conn.execute(
                "DELETE FROM autorizacion_envio WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
            ).rowcount
            conteos["identidad_canal"] = conn.execute(
                "DELETE FROM identidad_canal WHERE id=ANY(%s)", (identidades,)
            ).rowcount
            momento = ahora()
            pendientes = Jsonb(list(self.sistemas))
            conn.execute(
                """INSERT INTO tombstone(id,ambito,sujeto,revision,sistemas_pendientes,eliminado_at)
                VALUES(%s,%s,%s,1,%s,%s) ON CONFLICT(ambito,sujeto) DO UPDATE SET
                revision=tombstone.revision+1, sistemas_pendientes=EXCLUDED.sistemas_pendientes,
                eliminado_at=EXCLUDED.eliminado_at, propagado='{}'::jsonb""",
                (nuevo_id(), ambito, sujeto, pendientes, momento),
            )
            conn.execute(
                "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
                (
                    nuevo_id(),
                    ambito,
                    actor,
                    "ELIMINAR_SUJETO",
                    "tombstone",
                    Jsonb({"sujeto": sujeto, "conteos": conteos}),
                ),
            )
        # Los archivos se borran después del commit: si la transacción fallara, seguirían referenciados.
        for clave in claves:
            if self.privado:
                self.privado.eliminar(clave)
        return {"sujeto": sujeto, "conteos": conteos, "archivos": len(claves), "eliminado_at": momento}

    def pendientes_propagacion(self, ambito: str) -> list[dict]:
        with self.almacen.conexion() as conn:
            return conn.execute(
                """SELECT sujeto,revision,sistemas_pendientes,eliminado_at FROM tombstone
                WHERE ambito=%s AND sistemas_pendientes<>'[]'::jsonb ORDER BY eliminado_at""",
                (ambito,),
            ).fetchall()

    def confirmar_propagacion(self, ambito: str, sujeto: str, sistema: str, revision: int) -> bool:
        """Un sistema confirma que borró su copia de esa revisión del tombstone. Una confirmación de
        una revisión anterior (borrado repetido después) no la da por cumplida."""
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                "SELECT * FROM tombstone WHERE ambito=%s AND sujeto=%s FOR UPDATE", (ambito, sujeto)
            ).fetchone()
            if not fila or fila["revision"] != revision or sistema not in fila["sistemas_pendientes"]:
                return False
            restantes = [s for s in fila["sistemas_pendientes"] if s != sistema]
            conn.execute(
                """UPDATE tombstone SET sistemas_pendientes=%s, propagado=propagado||%s,
                revision=revision+1 WHERE id=%s""",
                (Jsonb(restantes), Jsonb({sistema: ahora().isoformat()}), fila["id"]),
            )
            return True

    def purgar_qr_vencidos(self, limite: int = 100) -> int:
        """Las imágenes QR salientes caducan a las 24 h: se borran los bytes y queda la fila."""
        with self.almacen.conexion() as conn:
            return conn.execute(
                """UPDATE medio_saliente SET contenido=NULL, eliminado_at=now(), revision=revision+1
                WHERE id IN (SELECT id FROM medio_saliente WHERE eliminado_at IS NULL AND expires_at<=now()
                ORDER BY expires_at LIMIT %s FOR UPDATE SKIP LOCKED)""",
                (limite,),
            ).rowcount

    def purgar_retencion(self, limite: int = 100) -> int:
        dias = self.almacen.settings.retencion_historial_dias
        if not dias:
            return 0
        corte = ahora() - timedelta(days=dias)
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                f"""SELECT c.id,c.ambito FROM conversacion c WHERE c.atencion IN ('AUTOMATICA','CERRADA')
                AND c.created_at<%(corte)s
                AND NOT EXISTS (SELECT 1 FROM mensaje m WHERE m.conversacion_id=c.id
                    AND m.occurred_at>=%(corte)s)
                AND NOT EXISTS (SELECT 1 FROM envio e WHERE e.conversacion_id=c.id
                    AND (e.estado='PENDIENTE' OR {frena("e")}))
                AND NOT EXISTS (SELECT 1 FROM tarea_seguimiento t WHERE t.conversacion_id=c.id
                    AND t.estado IN ('PENDIENTE','ASIGNADA'))
                ORDER BY c.created_at LIMIT %(limite)s FOR UPDATE SKIP LOCKED""",
                {"corte": corte, "limite": limite},
            ).fetchall()
            ids = [f["id"] for f in filas]
            _, claves = _borrar_conversaciones(conn, ids)
            for ambito in sorted({f["ambito"] for f in filas}):
                conn.execute(
                    "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
                    (
                        nuevo_id(), ambito, "retencion", "PURGAR_RETENCION", "conversacion",
                        Jsonb({"conversaciones": sum(f["ambito"] == ambito for f in filas), "dias": dias}),
                    ),
                )  # fmt: skip
        for clave in claves:
            if self.privado:
                self.privado.eliminar(clave)
        return len(ids)
