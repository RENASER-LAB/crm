"""Vínculo entre una persona de una red y su WhatsApp (spec 014 FR-026, SC-004). Lado del bot, con base.

Regla de oro: el vínculo existe solo si la persona escribe por WhatsApp el código `(r:…)` que recibió
en la red. El teléfono sale del propio canal de WhatsApp, ya verificado por Meta. Nunca se busca por
nombre, usuario ni parecido.
El token (tabla `portero_vinculo_token`) sirve una vez, vence a los 7 días y solo se guarda su hash.
"""

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import ahora, digest, nuevo_id
from renaser_conversacion.portero.dominio import vinculo


def emitir_token(conn, cuenta_canal_id, interlocutor: str) -> str | None:
    """Un token para esta persona de red; None si la cuenta aún no está en el portero (sin vínculo posible).

    Reemplaza al pendiente de la misma persona: el último enlace enviado es el único que vale.
    """
    _, _, persona = interlocutor.partition(":")
    cuenta = conn.execute(
        "SELECT id FROM portero_cuenta WHERE cuenta_canal_id=%s", (cuenta_canal_id,)
    ).fetchone()
    if not cuenta:
        return None
    t = ahora()
    conn.execute(
        """UPDATE portero_vinculo_token SET expira_en=%s
        WHERE cuenta_id=%s AND persona_externa=%s AND usado_en IS NULL AND expira_en>%s""",
        (t, cuenta["id"], persona, t),
    )
    token = vinculo.generar()
    conn.execute(
        """INSERT INTO portero_vinculo_token(id,persona_externa,cuenta_id,token_hash,expira_en)
        VALUES(%s,%s,%s,%s,%s)""",
        (nuevo_id(), persona, cuenta["id"], vinculo.hash_token(token), vinculo.expira(t)),
    )
    return token


def vincular_por_token(conn, cuenta_wa: dict, mensaje: dict) -> bool:
    """Si el mensaje de WhatsApp trae un `(r:…)` vigente, une la identidad de red con este teléfono.

    Un token inexistente, usado o vencido se ignora sin ruido (la conversación sigue normal). Devuelve True si
    quedó vinculado.
    """
    if mensaje["tipo"] != "text":
        return False
    token = vinculo.token_en(mensaje["texto"])
    if not token:
        return False
    t = ahora()
    fila = conn.execute(
        """SELECT k.id,k.persona_externa,k.expira_en,k.usado_en,p.id AS portero_cuenta,p.red,p.id_externo,
        p.cuenta_canal_id FROM portero_vinculo_token k JOIN portero_cuenta p ON p.id=k.cuenta_id
        WHERE k.token_hash=%s FOR UPDATE OF k""",
        (vinculo.hash_token(token),),
    ).fetchone()
    if not fila or not vinculo.vigente(fila["expira_en"], fila["usado_en"], t) or not fila["cuenta_canal_id"]:
        return False
    identidad = conn.execute(
        """SELECT * FROM identidad_canal WHERE cuenta_id=%s AND ambito=%s AND interlocutor=%s FOR UPDATE""",
        (fila["cuenta_canal_id"], cuenta_wa["ambito"], f"{fila['red']}:{fila['persona_externa']}"),
    ).fetchone()
    if not identidad:
        return False
    previo = ((identidad["evidencia"] or {}).get("vinculo")) or {}
    if previo and not previo.get("revocado") and previo.get("telefono") != mensaje["interlocutor"]:
        # Una persona de red ⇒ a lo sumo un teléfono. Cambiarlo exige revocar (una persona del equipo).
        return False
    evidencia_hash = digest(
        {
            "token": vinculo.hash_token(token),
            "mensaje": mensaje["payload_hash"],
            "telefono": mensaje["interlocutor"],
        }
    )
    vinc = {
        "metodo": "WHATSAPP_TOKEN",
        "telefono": mensaje["interlocutor"],
        "token_hash": vinculo.hash_token(token),
        "mensaje_whatsapp": str(mensaje["id"]),
        "evidence_hash": evidencia_hash,
        "verificado_en": t.isoformat(),
        "revocado": False,
    }
    conn.execute("UPDATE portero_vinculo_token SET usado_en=%s WHERE id=%s", (t, fila["id"]))
    conn.execute(
        """UPDATE identidad_canal SET evidencia=coalesce(evidencia,'{}'::jsonb)||%s,revision=revision+1
        WHERE id=%s""",
        (Jsonb({"vinculo": vinc}), identidad["id"]),
    )
    # El portero entrega al CRM el vínculo confirmado (contrato redes-feed-y-crm: `vinculos`), en orden.
    conn.execute(
        "INSERT INTO portero_sobre(id,tipo,cuerpo) VALUES(%s,'vinculo',%s)",
        (
            nuevo_id(),
            Jsonb(
                {
                    "red": fila["red"],
                    "cuenta": fila["id_externo"],
                    "id_externo": fila["persona_externa"],
                    "telefono": mensaje["interlocutor"],
                    "metodo": "WHATSAPP_TOKEN",
                    "evidence_hash": evidencia_hash,
                    "verificado_en": t.isoformat(),
                }
            ),
        ),
    )
    return True


def telefono_vinculado(identidad: dict) -> str | None:
    v = ((identidad.get("evidencia") or {}).get("vinculo")) or {}
    return v.get("telefono") if v and not v.get("revocado") else None


def suprimida(conn, ambito: str, interlocutor: str) -> bool:
    """¿Hay baja para esta persona? Una baja vale para todos sus canales vinculados, en cualquier sentido."""
    if conn.execute(
        "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s", (ambito, interlocutor)
    ).fetchone():
        return True
    # Esta persona (de red) está vinculada a un teléfono dado de baja...
    if conn.execute(
        """SELECT 1 FROM identidad_canal i JOIN supresion s ON s.ambito=i.ambito
        AND s.interlocutor=i.evidencia#>>'{vinculo,telefono}'
        WHERE i.ambito=%s AND i.interlocutor=%s
        AND coalesce(i.evidencia#>>'{vinculo,revocado}','false')='false'""",
        (ambito, interlocutor),
    ).fetchone():
        return True
    # ...o este teléfono tiene una identidad de red dada de baja.
    return bool(
        conn.execute(
            """SELECT 1 FROM identidad_canal i JOIN supresion s ON s.ambito=i.ambito
            AND s.interlocutor=i.interlocutor
            WHERE i.ambito=%s AND i.evidencia#>>'{vinculo,telefono}'=%s
            AND coalesce(i.evidencia#>>'{vinculo,revocado}','false')='false'""",
            (ambito, interlocutor),
        ).fetchone()
    )
