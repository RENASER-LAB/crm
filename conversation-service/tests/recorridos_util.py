"""Definiciones y siembra de recorridos para las pruebas (spec 012)."""

from copy import deepcopy
from uuid import uuid4

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import digest, nuevo_id

CODIGO_A, CODIGO_B = "abcd2345", "bcde3456"


def paso(id, estado, texto, opciones=(), **extra):
    return {
        "id": id,
        "titulo": id.capitalize(),
        "estado": estado,
        "mensaje": {"texto": texto},
        "opciones": list(opciones),
        **extra,
    }


def opcion(id, texto, tipo, **accion):
    return {"id": id, "texto": texto, "accion": {"tipo": tipo, **accion}}


def gratuita() -> dict:
    return {
        "tipo": "GRATUITO",
        "inicio": "bienvenida",
        "pasos": [
            paso(
                "bienvenida",
                "INTERES",
                "¡Hola! Gracias por escribir sobre {{evento}} del {{fecha}} en {{lugar}}.",
                [
                    opcion("o1", "Quiero inscribirme", "INSCRIBIR"),
                    opcion("o2", "Más detalles", "IR_A_PASO", paso="detalles"),
                    opcion("o3", "Hablar con alguien", "DERIVAR"),
                ],
            ),
            paso(
                "detalles",
                "INTERES",
                "Será {{fecha}} a las {{hora}}. Lugar: {{lugar}}.",
                [
                    opcion("o1", "Quiero inscribirme", "INSCRIBIR"),
                    opcion("o2", "Cómo llegar", "DATO_EVENTO", campo="como_llegar"),
                    opcion("o3", "Volver", "IR_A_PASO", paso="bienvenida"),
                ],
            ),
            paso(
                "gracias",
                "SIGUIENTE_PASO",
                "¡Gracias por venir!",
                [opcion("o1", "Terminar", "TERMINAR")],
                alcanza_por_hecho=True,
            ),
        ],
    }


def pagada() -> dict:
    return {
        "tipo": "PAGADO",
        "inicio": "bienvenida",
        "pasos": [
            paso(
                "bienvenida",
                "INTERES",
                "Hola, te cuento de {{evento}}.",
                [opcion("o1", "Ver condiciones", "IR_A_PASO", paso="condiciones")],
            ),
            paso(
                "condiciones",
                "CONDICIONES",
                "La inversión es {{precio}}.",
                [
                    opcion("o1", "Pagar", "ENLACE_PAGO"),
                    opcion("o2", "Hablar con alguien", "DERIVAR"),
                ],
            ),
            paso(
                "checkout",
                "CHECKOUT",
                "Aquí está tu enlace: {{enlace_pago}}",
                [opcion("o1", "Ya pagué", "DERIVAR")],
            ),
            paso("pago_ok", "PAGO_CONFIRMADO", "¡Recibimos tu pago!", [], alcanza_por_hecho=True),
        ],
    }


def con_texto(definicion: dict, paso_id: str, texto: str) -> dict:
    nueva = deepcopy(definicion)
    next(p for p in nueva["pasos"] if p["id"] == paso_id)["mensaje"] = {"texto": texto}
    return nueva


def sembrar_version(almacen, ambito, campana_id, codigo, definicion, version=1, vigente=True):
    """Guarda una versión como si el feed la hubiera entregado."""
    with almacen.conexion() as conn:
        if vigente:
            conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (campana_id,))
        conn.execute(
            """INSERT INTO recorrido_version(campana_id,version,ambito,codigo,tipo,huella,definicion,vigente)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                campana_id,
                version,
                ambito,
                codigo,
                definicion["tipo"],
                digest(definicion),
                Jsonb(definicion),
                vigente,
            ),
        )


def campana_ficticia(codigo=CODIGO_A, nombre="Campaña ficticia", ciudad="Arequipa", acceso="GRATIS", **extra):
    """Los `facts` de una publicación CAMPANA, con lo que llenan los marcadores."""
    campana_id, evento_id = uuid4(), uuid4()
    facts = {
        "campana_id": str(campana_id),
        "evento_id": str(evento_id),
        "nombre": nombre,
        "codigo": codigo,
        "ciudad": ciudad,
        "acceso": acceso,
        "como_llegar": "Frente al parque, segundo piso.",
        "quien_dirige": "Ana Torres",
        **extra,
    }
    return campana_id, evento_id, facts


def publicar(almacen, ambito, fuente, entidad, tipo, facts, palabras=(), revision=1, respuesta="x"):
    contenido = {"type": tipo, "palabras": list(palabras), "respuesta": respuesta, "facts": facts}
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            valid_until,approved_by) VALUES(%s,%s,%s,%s,%s,%s,now(),now()+interval '30 days','crm:test')""",
            (nuevo_id(), ambito, fuente, entidad, revision, Jsonb(contenido)),
        )
