"""Confirmación de la baja (spec 046): a quien escribe BAJA se le manda UN solo mensaje, «Listo ✅ No te
volveremos a escribir.», y después nada más, nunca.

Va como respuesta dentro de la ventana de 24 h (la persona acaba de escribir) y es idempotente: la clave del
envío es la baja misma (`baja:<id de la supresión>`), así que escribir BAJA otra vez o repetir el webhook no
manda otra. La política (`politica.rechazar`) deja pasar este texto exacto con el origen BAJA aunque la
persona esté suprimida; cualquier otro mensaje sigue bloqueado.
"""

from datetime import timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import CONFIRMACION_BAJA, ORIGEN_BAJA

VENTANA = timedelta(hours=24)
VIGENCIA_ENVIO = timedelta(minutes=5)


def corresponde(cuenta: dict, escribio_en) -> bool:
    """Solo un número que ya atiende el bot (fase NUEVO y activo) y con la ventana de 24 h abierta."""
    return (
        cuenta["fase"] == "NUEVO"
        and cuenta["estado"] == "ACTIVO"
        and cuenta["proveedor"] == "whatsapp"
        and escribio_en + VENTANA > ahora()
    )


def encolar(conn, cuenta: dict, convo: dict, secuencia: int, supresion_id, escribio_en) -> bool:
    """Deja el mensaje y su envío listos, en la transacción del ingreso. `secuencia` es la del mensaje de la
    persona; la confirmación toma la siguiente. False si no corresponde enviarla."""
    if not corresponde(cuenta, escribio_en):
        return False
    contenido = {"type": "text", "body": CONFIRMACION_BAJA}
    autorizacion, mensaje, envio = nuevo_id(), nuevo_id(), nuevo_id()
    conn.execute(
        """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,valid_until)
        VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
        (
            autorizacion,
            cuenta["ambito"],
            cuenta["id"],
            _interlocutor(conn, convo),
            Jsonb(
                {"origen": "WHATSAPP", "proposito": "confirmacion_baja", "supresion_id": str(supresion_id)}
            ),
            escribio_en + VENTANA,
        ),
    )
    conn.execute(
        """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,contenido,
        payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE','text',%s,%s,%s,%s)""",
        (
            mensaje,
            cuenta["ambito"],
            cuenta["id"],
            convo["id"],
            secuencia + 1,
            CONFIRMACION_BAJA,
            Jsonb(contenido),
            digest(contenido),
            ahora(),
        ),
    )
    conn.execute(
        """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,payload_hash,
        origen,contenido,autorizacion,expected_revision,valid_until)
        VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) ON CONFLICT(ambito,idempotency_key) DO NOTHING""",
        (
            envio,
            cuenta["ambito"],
            cuenta["id"],
            convo["id"],
            mensaje,
            f"baja:{supresion_id}",
            digest(contenido),
            ORIGEN_BAJA,
            Jsonb(contenido),
            Jsonb({"id": str(autorizacion), "revision": 1}),
            convo["revision"] + 1,
            ahora() + VIGENCIA_ENVIO,
        ),
    )
    conn.execute(
        "UPDATE conversacion SET secuencia=%s,revision=revision+1 WHERE id=%s", (secuencia + 1, convo["id"])
    )
    return True


def _interlocutor(conn, convo: dict) -> str:
    return conn.execute(
        "SELECT interlocutor FROM identidad_canal WHERE id=%s", (convo["identidad_id"],)
    ).fetchone()["interlocutor"]
