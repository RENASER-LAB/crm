"""Ayudas para las pruebas de redes sociales (spec 014): cuentas, eventos del portero y filas."""

import hashlib
from datetime import timedelta

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

IG = "17841400000001"
PERSONA = "9001"
INTERLOCUTOR = f"instagram:{PERSONA}"
HASH = hashlib.sha256(b"crudo").hexdigest()


def cuenta_instagram(almacen, ambito="renaser-demo", externa=IG, con_portero=True):
    """Una cuenta de Instagram ya activa (fase NUEVO) y, si se pide, su fila en el portero."""
    with almacen.conexion() as conn:
        cuenta = conn.execute(
            """INSERT INTO cuenta_canal(id,ambito,proveedor,cuenta_externa,fase)
            VALUES(%s,%s,'instagram',%s,'NUEVO') RETURNING *""",
            (nuevo_id(), ambito, externa),
        ).fetchone()
        if con_portero:
            conn.execute(
                "INSERT INTO portero_cuenta(id,red,id_externo,usuario,cuenta_canal_id) "
                "VALUES(%s,'instagram',%s,'renaser',%s)",
                (nuevo_id(), externa, cuenta["id"]),
            )
    return cuenta


def token_servicio(almacen, cuenta):
    return Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["channel:send"], [cuenta["id"]])


def cabeceras(token, clave=None):
    h = {"Authorization": f"Bearer {token}"}
    if clave:
        h["Idempotency-Key"] = clave
    return h


def evento_base(tipo, evento_id, persona=PERSONA, cuenta=IG, ocurrio_en=None, **extra):
    return {
        "evento_id": evento_id,
        "red": "INSTAGRAM",
        "cuenta_externa": cuenta,
        "ocurrio_en": (ocurrio_en or ahora().replace(microsecond=0)).isoformat(),
        "persona": {"id_externo": persona, "usuario": "rosa_ig"},
        "crudo_hash": HASH,
        "tipo": tipo,
        **extra,
    }


def mensaje(evento_id, texto, **kw):
    return evento_base("MENSAJE", evento_id, mensaje_id=evento_id.split(":")[-1], texto=texto, **kw)


def disparo(evento_id=f"instagram:{IG}:c1", comentario="c1", hace=timedelta(0), codigo="7k2m9qxa", **kw):
    return evento_base(
        "DISPARO",
        evento_id,
        ocurrio_en=(ahora() - hace).replace(microsecond=0),
        comentario_id=comentario,
        publicacion="reel-1",
        regla_id=str(nuevo_id()),
        campana_codigo=codigo,
        contenido_inicial={
            "texto": "Te mandamos el catálogo. Toca el botón.",
            "botones": [{"titulo": "Quiero el catálogo", "payload": "catalogo:si"}],
        },
        ventana="PRIVADA_7D",
        **kw,
    )


def filas(almacen, tabla, orden="created_at"):
    with almacen.conexion() as conn:
        return conn.execute(f"SELECT * FROM {tabla} ORDER BY {orden}").fetchall()  # noqa: S608
