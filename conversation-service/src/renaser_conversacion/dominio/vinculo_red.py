# ruff: noqa: E501  (docstrings y SQL largos, por legibilidad)
"""Vínculo entre una persona de una red y su WhatsApp (spec 014 FR-026, SC-004). Lado del bot, con base.

Regla de oro: el vínculo existe solo si la persona escribe por WhatsApp el código `(r:…)` que recibió en la red
**y además lo confirma**. El teléfono sale del propio canal de WhatsApp, ya verificado por Meta. Nunca se busca
por nombre, usuario ni parecido. Los pasos:

1. Llega por WhatsApp un mensaje con `(r:…)` vigente: el token queda **pendiente** de confirmar para ese teléfono
   (`iniciar_vinculo`, en el ingreso; todavía no se une nada).
2. El bot pregunta «¿Eres @usuario de Instagram?» con Sí / No (`Vinculos.responder`, en el turno). Un código
   reenviado a otra persona se detiene aquí: esa persona dirá que no, o no contestará.
3. Con «Sí» el vínculo queda hecho (`aplicar_efecto`, en la misma transacción que la respuesta) y el bot avisa
   **por la red**: «Tu cuenta quedó vinculada a un WhatsApp terminado en NNNN; si no fuiste tú, responde NO».
4. Si en la red la persona responde «NO» (`revocar_por_aviso`), el vínculo se revoca y el CRM lo sabe.

El token (tabla `portero_vinculo_token`) sirve una vez, vence a los 7 días y solo se guarda su hash.
"""

from datetime import timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.dominio.modelos import Propuesta, ahora, digest, nuevo_id
from renaser_conversacion.portero.dominio import vinculo
from renaser_conversacion.portero.dominio.normalizacion import normalizar

ID_SI = "vinculo:si"
ID_NO = "vinculo:no"
PENDIENTE_VIGENCIA = timedelta(hours=1)
AVISO_VIGENCIA = timedelta(days=7)
RED_NOMBRE = {"instagram": "Instagram", "messenger": "Facebook", "tiktok": "TikTok"}
SI = {"si", "yo", "soy yo", "claro", "correcto"}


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


def _identidad_de_red(conn, fila, ambito):
    return conn.execute(
        """SELECT * FROM identidad_canal WHERE cuenta_id=%s AND ambito=%s AND interlocutor=%s FOR UPDATE""",
        (fila["cuenta_canal_id"], ambito, f"{fila['red']}:{fila['persona_externa']}"),
    ).fetchone()


def _usuario(identidad) -> dict:
    u = (identidad["evidencia"] or {}).get("usuario")
    return {"usuario": u} if u else {}


def _ocupada_por_otro(identidad, telefono: str) -> bool:
    """Una persona de red ⇒ a lo sumo un teléfono. Cambiarlo exige revocar (una persona del equipo)."""
    previo = ((identidad["evidencia"] or {}).get("vinculo")) or {}
    return bool(previo and not previo.get("revocado") and previo.get("telefono") != telefono)


def iniciar_vinculo(conn, cuenta_wa: dict, mensaje: dict) -> bool:
    """Si el mensaje de WhatsApp trae un `(r:…)` vigente, lo deja **pendiente** de confirmar para este teléfono.

    No une nada todavía. Un token inexistente, usado o vencido se ignora sin ruido (la conversación sigue normal).
    Devuelve True si quedó pendiente.
    """
    if mensaje["tipo"] != "text":
        return False
    token = vinculo.token_en(mensaje["texto"])
    if not token:
        return False
    t = ahora()
    fila = conn.execute(
        """SELECT k.id,k.persona_externa,k.expira_en,k.usado_en,p.red,p.cuenta_canal_id
        FROM portero_vinculo_token k JOIN portero_cuenta p ON p.id=k.cuenta_id
        WHERE k.token_hash=%s FOR UPDATE OF k""",
        (vinculo.hash_token(token),),
    ).fetchone()
    if not fila or not vinculo.vigente(fila["expira_en"], fila["usado_en"], t) or not fila["cuenta_canal_id"]:
        return False
    identidad = _identidad_de_red(conn, fila, cuenta_wa["ambito"])
    if not identidad or _ocupada_por_otro(identidad, mensaje["interlocutor"]):
        return False
    conn.execute(
        "UPDATE portero_vinculo_token SET pendiente_telefono=%s,pendiente_en=%s,pregunta_en=NULL WHERE id=%s",
        (mensaje["interlocutor"], t, fila["id"]),
    )
    return True


def pendiente(conn, telefono: str) -> dict | None:
    """El token que este teléfono acaba de presentar y aún no confirmó (la última hora)."""
    return conn.execute(
        """SELECT k.*,p.red,p.id_externo,p.cuenta_canal_id FROM portero_vinculo_token k
        JOIN portero_cuenta p ON p.id=k.cuenta_id
        WHERE k.pendiente_telefono=%s AND k.usado_en IS NULL AND k.expira_en>now()
        AND k.pendiente_en>now()-%s::interval ORDER BY k.pendiente_en DESC LIMIT 1""",
        (telefono, PENDIENTE_VIGENCIA),
    ).fetchone()


def _opcion(contenido: dict) -> str:
    interactivo = (contenido or {}).get("interactive", {})
    return (interactivo.get("button_reply") or interactivo.get("list_reply") or {}).get("id", "")


class PropuestaVinculo(Propuesta):
    """Sí / No construidos por código; nunca por el modelo."""

    contenido: ContenidoInteractivo | None = None
    efecto_vinculo: dict | None = None


class Vinculos:
    """Atiende en el turno de WhatsApp la confirmación de un `(r:…)` (antes que cualquier otro flujo)."""

    def __init__(self, almacen):
        self.almacen = almacen

    def responder(self, turno: dict) -> Propuesta | None:
        if not turno["entradas"]:
            return None
        if turno.get("proveedor", "whatsapp") != "whatsapp":
            return self._revocacion(turno)
        with self.almacen.conexion() as conn:
            k = pendiente(conn, turno["interlocutor"])
            if not k:
                return None
            usuario = None
            if k["cuenta_canal_id"]:
                f = conn.execute(
                    """SELECT evidencia->>'usuario' AS usuario FROM identidad_canal
                    WHERE cuenta_id=%s AND interlocutor=%s""",
                    (k["cuenta_canal_id"], f"{k['red']}:{k['persona_externa']}"),
                ).fetchone()
                usuario = f["usuario"] if f else None
        red = RED_NOMBRE.get(k["red"], k["red"].title())
        efecto = {"token_id": str(k["id"])}
        if k["pregunta_en"] is None:
            quien = f"@{usuario}" if usuario else "la persona que nos escribió"
            cuerpo = f"¿Eres {quien} de {red}? Así unimos tu cuenta con este WhatsApp."
            return PropuestaVinculo(
                respuesta=cuerpo,
                motivo="vinculo_pregunta",
                contenido=ContenidoInteractivo(
                    type="interactive",
                    body=cuerpo,
                    buttons=[{"id": ID_SI, "title": "Sí, soy yo"}, {"id": ID_NO, "title": "No"}],
                ),
                efecto_vinculo={**efecto, "accion": "preguntar"},
            )
        entrada = turno["entradas"][-1]
        boton = _opcion(entrada.get("contenido") or {})
        texto = normalizar(entrada.get("texto") or "")
        if boton == ID_SI or (not boton and texto in SI):
            return PropuestaVinculo(
                respuesta="Listo, tu cuenta quedó vinculada. Seguimos por aquí.",
                motivo="vinculo_confirmado",
                efecto_vinculo={**efecto, "accion": "confirmar"},
            )
        if boton == ID_NO or (not boton and texto == "no"):
            return PropuestaVinculo(
                respuesta="De acuerdo, no se vinculó nada. Si quieres, escríbenos tu consulta.",
                motivo="vinculo_rechazado",
                efecto_vinculo={**efecto, "accion": "rechazar"},
            )
        return None

    def _revocacion(self, turno: dict) -> Propuesta | None:
        """En la red: la persona respondió NO al aviso y ya se desvinculó; se le confirma una sola vez."""
        with self.almacen.conexion() as conn:
            f = conn.execute(
                """SELECT evidencia->'vinculo' AS v FROM identidad_canal WHERE id=%s""",
                (turno["identidad_id"],),
            ).fetchone()
        v = (f or {}).get("v") or {}
        if not v.get("revocado") or v.get("motivo_revocacion") != "respuesta_no_al_aviso" or v.get("avisada"):
            return None
        return PropuestaVinculo(
            respuesta="Listo, desvinculamos tu cuenta de ese WhatsApp. Gracias por avisarnos.",
            motivo="vinculo_revocado",
            efecto_vinculo={"accion": "revocacion_avisada"},
        )


def aplicar_efecto(conn, turno: dict, efecto: dict) -> None:
    """Lo que la respuesta del turno cambia, en SU transacción (si el turno se descarta, nada de esto queda)."""
    t = ahora()
    if efecto["accion"] == "revocacion_avisada":
        conn.execute(
            """UPDATE identidad_canal SET evidencia=jsonb_set(evidencia,'{vinculo,avisada}','true'::jsonb),revision=revision+1
            WHERE id=%s AND evidencia#>'{vinculo}' IS NOT NULL""",
            (turno["identidad_id"],),
        )
        return
    fila = conn.execute(
        """SELECT k.*,p.red,p.id_externo,p.cuenta_canal_id FROM portero_vinculo_token k
        JOIN portero_cuenta p ON p.id=k.cuenta_id WHERE k.id=%s FOR UPDATE OF k""",
        (efecto["token_id"],),
    ).fetchone()
    if not fila or fila["usado_en"] is not None or fila["pendiente_telefono"] != turno["interlocutor"]:
        return
    accion = efecto["accion"]
    if accion == "preguntar":
        conn.execute("UPDATE portero_vinculo_token SET pregunta_en=%s WHERE id=%s", (t, fila["id"]))
    elif accion == "rechazar":
        conn.execute(
            "UPDATE portero_vinculo_token SET pendiente_telefono=NULL,pendiente_en=NULL,pregunta_en=NULL WHERE id=%s",
            (fila["id"],),
        )
    elif accion == "confirmar" and fila["pregunta_en"] is not None and fila["expira_en"] > t:
        _confirmar(conn, turno, fila, t)


def _confirmar(conn, turno: dict, fila: dict, t) -> None:
    identidad = _identidad_de_red(conn, fila, turno["ambito"])
    if not identidad or _ocupada_por_otro(identidad, turno["interlocutor"]):
        return
    entrada = turno["entradas"][-1]
    evidencia_hash = digest(
        {
            "token": fila["token_hash"],
            "confirmacion": str(entrada["id"]),
            "telefono": turno["interlocutor"],
        }
    )
    vinc = {
        "metodo": "WHATSAPP_TOKEN",
        "telefono": turno["interlocutor"],
        "token_hash": fila["token_hash"],
        "mensaje_whatsapp": str(entrada["id"]),
        "evidence_hash": evidencia_hash,
        "verificado_en": t.isoformat(),
        "confirmado_por_la_persona": True,
        "aviso_en": t.isoformat(),
        "revocado": False,
    }
    conn.execute(
        "UPDATE portero_vinculo_token SET usado_en=%s,pendiente_telefono=NULL,pendiente_en=NULL WHERE id=%s",
        (t, fila["id"]),
    )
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
                    "telefono": "+" + turno["interlocutor"],
                    **_usuario(identidad),
                    "metodo": "WHATSAPP_TOKEN",
                    "evidence_hash": evidencia_hash,
                    "verificado_en": t.isoformat(),
                }
            ),
        ),
    )
    _avisar_en_la_red(conn, fila, turno["interlocutor"])


def _avisar_en_la_red(conn, fila: dict, telefono: str) -> None:
    """«Tu cuenta quedó vinculada a un WhatsApp terminado en NNNN; si no fuiste tú, responde NO».

    Va por la red, como una respuesta normal que el bot decide y el portero ejecuta. Si la ventana de la red ya
    se cerró, la política del despachador lo rechaza y queda dicho en el envío: no se fuerza."""
    from renaser_conversacion.dominio.envios_crm import EnviosCRM
    from renaser_conversacion.dominio.redes import crear_saliente_remoto

    cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (fila["cuenta_canal_id"],)).fetchone()
    if not cuenta:
        return
    convo = EnviosCRM._conversacion(conn, cuenta, f"{fila['red']}:{fila['persona_externa']}")
    terminacion = telefono[-4:]
    texto = (
        f"Tu cuenta quedó vinculada a un WhatsApp terminado en {terminacion}. "
        "Si no fuiste tú, responde NO y lo desvinculamos."
    )
    crear_saliente_remoto(
        conn,
        cuenta,
        convo,
        {"type": "text", "body": texto},
        clave=f"aviso-vinculo:{fila['id']}",
        ventana="MENSAJERIA_24H",
        proposito="aviso_de_vinculo",
    )


def revocar_por_aviso(conn, cuenta: dict, convo: dict, texto: str) -> bool:
    """La persona responde «NO» al aviso de vínculo (hasta 7 días después): se desvincula y el CRM lo sabe."""
    if normalizar(texto) != "no":
        return False
    identidad = conn.execute(
        "SELECT * FROM identidad_canal WHERE id=%s FOR UPDATE", (convo["identidad_id"],)
    ).fetchone()
    v = ((identidad["evidencia"] or {}).get("vinculo")) or {}
    t = ahora()
    if not v or v.get("revocado") or not v.get("aviso_en"):
        return False
    from datetime import datetime

    if t - datetime.fromisoformat(v["aviso_en"]) > AVISO_VIGENCIA:
        return False
    v = {**v, "revocado": True, "revocado_en": t.isoformat(), "motivo_revocacion": "respuesta_no_al_aviso"}
    conn.execute(
        """UPDATE identidad_canal SET evidencia=coalesce(evidencia,'{}'::jsonb)||%s,revision=revision+1
        WHERE id=%s""",
        (Jsonb({"vinculo": v}), identidad["id"]),
    )
    red, _, persona = convo["interlocutor"].partition(":")
    conn.execute(
        """UPDATE portero_vinculo_token SET revocado_en=%s WHERE token_hash=%s""",
        (t, v.get("token_hash")),
    )
    cuenta_portero = conn.execute(
        "SELECT id_externo FROM portero_cuenta WHERE cuenta_canal_id=%s", (cuenta["id"],)
    ).fetchone()
    if cuenta_portero:
        conn.execute(
            "INSERT INTO portero_sobre(id,tipo,cuerpo) VALUES(%s,'vinculo',%s)",
            (
                nuevo_id(),
                Jsonb(
                    {
                        "red": red,
                        "cuenta": cuenta_portero["id_externo"],
                        "id_externo": persona,
                        "telefono": "+" + v["telefono"],
                        **_usuario(identidad),
                        "metodo": "WHATSAPP_TOKEN",
                        "evidence_hash": v["evidence_hash"],
                        "verificado_en": v["verificado_en"],
                        "revocado": True,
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
