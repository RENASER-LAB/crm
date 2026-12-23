"""El envío del que no se sabe si salió (`INCIERTO`) y lo que espera detrás de él (spec 053).

Nunca se repite solo. Frena su chat hasta que llega el aviso de WhatsApp o hasta que quien atiende decide
seguir sin esperarlo; entonces el envío queda como estaba, pero deja de frenar."""

from datetime import timedelta

# El motivo de un INCIERTO que ya no frena. Un aviso posterior de WhatsApp lo corrige igual que a los demás.
LIBERADO = "seguir_sin_esperar"
# Lo que se espera antes de poder seguir: el aviso suele llegar en segundos.
ESPERA = timedelta(minutes=2)


def frena(alias: str = "") -> str:
    """SQL: ese envío está saliendo, o no se sabe si salió y nadie decidió seguir sin él."""
    a = alias and alias + "."
    return f"({a}estado='DESPACHANDO' OR ({a}estado='INCIERTO' AND {a}motivo IS DISTINCT FROM '{LIBERADO}'))"


# Desde cuándo está en duda un envío del equipo que todavía frena; nulo en los demás. Al quedar INCIERTO,
# `lease_until` guarda ese momento (y al liberarlo, cuándo se liberó).
# Los de antes de la spec 053 no lo tienen.
DUDOSO_DESDE = f"""CASE WHEN e.estado='INCIERTO' AND e.origen='MANUAL' AND {frena("e")}
    THEN coalesce(e.lease_until,e.created_at) END AS dudoso_desde"""


def conservar_cola_del_equipo(conn, conversacion: dict, revision: int) -> None:
    """La persona escribió con algo del equipo en cola. Si ahí hay un archivo o un envío en duda, que son los
    que pueden tardar, toda la cola de quien atiende sigue valiendo, también los textos de antes y lo que
    esperaba al pulsar «Seguir sin esperar». Una cola solo de textos se anula, como siempre. Lo demás que la
    frena (baja, 24 h, vencimiento, tope, responsable) se revisa al despachar. `conversacion` es la de antes
    del mensaje; `revision`, la que dejó."""
    if conversacion["atencion"] != "TOMADA" or not conversacion["operador_id"]:
        return
    conn.execute(
        f"""UPDATE envio e SET expected_revision=%(nueva)s,revision=revision+1
        WHERE e.conversacion_id=%(id)s AND e.estado='PENDIENTE' AND e.origen='MANUAL'
        AND e.operador_envio=%(operador)s AND e.expected_revision=%(antes)s
        AND EXISTS(SELECT 1 FROM envio otro
            WHERE otro.conversacion_id=e.conversacion_id AND otro.origen='MANUAL' AND (
                (otro.estado='INCIERTO' AND ({frena("otro")} OR e.created_at<=otro.lease_until))
                OR (otro.contenido ? 'archivo_id' AND (otro.estado='DESPACHANDO'
                    OR (otro.estado='PENDIENTE' AND otro.operador_envio=%(operador)s
                        AND otro.expected_revision=%(antes)s)))))""",
        {
            "nueva": revision,
            "antes": conversacion["revision"],
            "id": conversacion["id"],
            "operador": conversacion["operador_id"],
        },
    )
