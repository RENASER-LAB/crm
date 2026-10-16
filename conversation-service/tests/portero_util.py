"""Ayudas de las pruebas del portero: cuentas, ajustes y apps con canales falsos. Nada de red real."""

import base64
from datetime import UTC, datetime, timedelta

import httpx
from psycopg.types.json import Jsonb
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.portero import cifrado
from renaser_conversacion.portero.ajustes import AjustesPortero
from renaser_conversacion.portero.app import crear_app_portero
from renaser_conversacion.portero.canales.firma import firma_esperada
from renaser_conversacion.portero.canales.registro import RegistroCanales
from renaser_conversacion.portero.workers.bot import BotFalso
from renaser_conversacion.portero.workers.sobre import CrmFalso

CLAVE = base64.b64encode(b"k" * 32).decode()
SECRETO = "secreto-falso"
SECRETO_FB = "secreto-facebook"
VERIFICACION = "verificacion-falsa"
SERVICIO = "servicio-falso"


def ajustes(**kw) -> AjustesPortero:
    base = {
        "secreto_app_instagram": SecretStr(SECRETO),
        "secreto_app_facebook": SecretStr(SECRETO_FB),
        "token_verificacion": SecretStr(VERIFICACION),
        "clave_transito": SecretStr(CLAVE),
        "servicio_token": SecretStr(SERVICIO),
    }
    return AjustesPortero(**(base | kw))


def crear_cuenta(
    almacen,
    red="instagram",
    id_externo="17841400000000001",
    *,
    estado="ACTIVA",
    token="token-de-prueba",
    limites=None,
    vence_en=None,
    sondeo=False,
    webhook=True,
    canal=False,
    proposito=None,
    campana=None,
    valido=True,
    **propositos,
):
    """Una cuenta del portero. `proposito` (spec 016): NINGUNO, EVENTO, GENERICO, SOLO_ENLACE o HUMANO; sin
    él, la cuenta nace como en producción, en NINGUNO. `campana` es el código de su campaña."""
    cuenta_id = nuevo_id()
    with almacen.conexion() as conn:
        canal_id = None
        if canal:
            canal_id = conn.execute(
                """INSERT INTO cuenta_canal(id, ambito, proveedor, cuenta_externa, fase)
                VALUES (%s, 'renaser-demo', %s, %s, 'NUEVO') RETURNING id""",
                (nuevo_id(), red, id_externo),
            ).fetchone()["id"]
        conn.execute(
            """INSERT INTO portero_cuenta(id, red, id_externo, usuario, estado, credencial_cifrada, vence_en,
            limites, sondeo, webhook_suscrito, cuenta_canal_id) VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                cuenta_id,
                red,
                id_externo,
                "@" + id_externo[-4:],
                estado,
                cifrado.cifrar(CLAVE, token) if token else None,
                vence_en,
                Jsonb(limites or {}),
                sondeo,
                webhook,
                canal_id,
            ),
        )
        if proposito:
            valores = {
                "proposito": proposito,
                "proposito_valido": valido,
                "proposito_campana_codigo": campana,
                **{f"proposito_{k}": v for k, v in propositos.items()},
            }
            if "proposito_preguntas" in valores:
                valores["proposito_preguntas"] = Jsonb(valores["proposito_preguntas"])
            sets = ", ".join(f"{k}=%s" for k in valores)
            conn.execute(f"UPDATE portero_cuenta SET {sets} WHERE id=%s", (*valores.values(), cuenta_id))
    return cuenta_id


def sin_red(req):
    raise AssertionError("las pruebas no llaman a Meta")


def reales():
    """Adaptadores reales de Meta con un transporte que falla si alguien intenta salir a la red."""
    return RegistroCanales.reales(ajustes(), cliente=httpx.Client(transport=httpx.MockTransport(sin_red)))


def firmado(cuerpo: bytes, secreto: str = SECRETO) -> dict:
    return {"X-Hub-Signature-256": firma_esperada(secreto, cuerpo)}


def app_portero(almacen, canales=None, **kw):
    canales = canales or reales()
    return crear_app_portero(
        almacen.settings,
        ajustes(),
        almacen,
        canales,
        bot=kw.pop("bot", BotFalso()),
        crm_sobre=kw.pop("crm", CrmFalso()),
        con_trabajadores=False,
        **kw,
    ), canales


def en_el_pasado(**kw):
    return datetime.now(UTC) - timedelta(**kw)


def crear_regla(
    almacen,
    cuenta_id,
    *,
    palabras=("catalogo",),
    prioridad=10,
    campana="cat-oct",
    acciones=None,
    publicacion="reel1",
    alcance="PUBLICACION",
    variaciones=("¡Gracias! Te escribimos por mensaje directo.",),
    excluir=("no quiero",),
    activa=True,
):
    regla_id = nuevo_id()
    acciones = acciones or [
        {"accion": "RESPONDER_PUBLICO"},
        {
            "accion": "ENVIAR_DM",
            "texto": "Aquí tienes el catálogo",
            "botones": [{"titulo": "Recibir catálogo", "payload": "cat:ver"}],
        },
        {"accion": "ETIQUETAR"},
    ]
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO portero_regla(id, cuenta_id, alcance, publicacion_externa, disparador, parametros,
            acciones, prioridad, campana_codigo, etiqueta, variaciones, activa)
            VALUES (%s,%s,%s,%s,'PALABRA_EN_COMENTARIO',%s,%s,%s,%s,'catalogo',%s,%s)""",
            (
                regla_id,
                cuenta_id,
                alcance,
                publicacion,
                Jsonb({"palabras": list(palabras), "modo": "PALABRA_EXACTA", "excluir": list(excluir)}),
                Jsonb(acciones),
                prioridad,
                campana,
                list(variaciones),
                activa,
            ),
        )
    return regla_id


def crear_regla_generica(
    almacen,
    cuenta_id,
    disparador,
    acciones,
    *,
    parametros=None,
    prioridad=10,
    campana=None,
    etiqueta=None,
    variaciones=(),
    alcance="TODAS",
    campana_modo=None,
):
    """Una regla de cualquier disparador (DM, historias, derivación...), para probar el procesador real."""
    regla_id = nuevo_id()
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO portero_regla(id, cuenta_id, alcance, disparador, parametros, acciones, prioridad,
            campana_codigo, etiqueta, variaciones, activa, campana_modo)
            VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,true,%s)""",
            (
                regla_id,
                cuenta_id,
                alcance,
                disparador,
                Jsonb(parametros or {}),
                Jsonb(acciones),
                prioridad,
                campana,
                etiqueta,
                list(variaciones),
                campana_modo or ("EXPLICITA" if campana else "NINGUNA"),
            ),
        )
    return regla_id
