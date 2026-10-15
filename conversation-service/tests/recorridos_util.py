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


class Mundo:
    """Un bot con campañas publicadas y una persona que escribe; cierra cada turno como la cadena real."""

    def __init__(self, almacen, cuenta, herramientas=None, coordinador=None):
        from datetime import timedelta

        from renaser_conversacion.dominio.modelos import ahora
        from renaser_conversacion.dominio.recorridos import Recorridos
        from renaser_conversacion.workers.cola import Cola

        self.almacen, self.cuenta = almacen, cuenta
        self.motor = Recorridos(almacen, herramientas, coordinador)
        self.cola = Cola(almacen)
        self.n = 0
        self.fecha = (ahora() + timedelta(days=5)).date()
        self.campanas, self.eventos = {}, {}

    def campana(
        self,
        codigo=CODIGO_A,
        definicion=None,
        version=1,
        ciudad="Arequipa",
        acceso="GRATIS",
        fecha=None,
        **extra,
    ):
        """Publica la campaña (CAMPANA + EVENTO) y, si hay definición, su versión del recorrido."""
        dia = {
            "dia_id": str(uuid4()),
            "fecha": (fecha or self.fecha).isoformat(),
            "inicio": "09:00:00",
            "fin": "13:00:00",
            "inicio_utc": "2099-01-01T14:00:00Z",
            "lugar": {"sede": "Hotel Ficticio", "direccion": "Av. Ejército 101", "maps_url": None},
        }
        campana_id, evento_id, facts = campana_ficticia(codigo, ciudad=ciudad, acceso=acceso, **extra)
        facts["dias"] = [dia["dia_id"]]
        evento = {
            "evento_id": str(evento_id),
            "slug": "taller" + codigo[:4],
            "nombre": "Taller de liderazgo",
            "inscripcion_whatsapp": True,
            "cierre_registro_min": 15,
            "consentimiento": {"texto": "Autorizo el uso de mis datos para el evento.", "version": "1"},
            "dias": [dia],
        }
        ambito = self.cuenta["ambito"]
        publicar(self.almacen, ambito, "crm:campana", f"campana:{campana_id}", "CAMPANA", facts)
        publicar(
            self.almacen, ambito, "crm:evento", f"evento:{evento_id}", "EVENTO", evento,
            respuesta="Taller de liderazgo",
        )  # fmt: skip
        if definicion is not None:
            sembrar_version(self.almacen, ambito, campana_id, codigo, definicion, version)
        self.campanas[codigo], self.eventos[codigo] = campana_id, evento_id
        return campana_id

    def relacionar(self, *codigos):
        """El CRM dice que la persona está inscrita en el evento de estas campañas."""
        ids = {str(self.eventos[c]) for c in codigos}

        async def inscritos(turno):
            return ids

        self.motor.eventos_del_crm = inscritos

    def crm_caido(self, lento=False):
        import asyncio

        async def falla(turno):
            if lento:
                await asyncio.sleep(30)
            raise RuntimeError("CRM caído")

        self.motor.eventos_del_crm = falla

    async def decir(self, texto="", *, boton=None, remitente="51999999001", completar=True, datos=()):
        from renaser_conversacion.dominio.modelos import Entrada, Propuesta, ahora

        self.n += 1
        contenido = (
            {"interactive": {"type": "button_reply", "button_reply": {"id": boton, "title": "x"}}}
            if boton
            else {"text": {"body": texto}}
        )
        self.almacen.ingresar(
            [
                Entrada(
                    cuenta_externa=self.cuenta["cuenta_externa"],
                    provider_message_id=f"w{self.n}",
                    remitente=remitente,
                    tipo="interactive" if boton else "text",
                    texto="" if boton else texto,
                    timestamp=ahora().replace(microsecond=0),
                    contenido=contenido,
                )
            ]
        )
        turno = self.cola.tomar()
        assert turno is not None, "la conversación no estaba disponible para el bot"
        propuesta = await self.motor.atender(turno)
        if completar:
            propuesta_final = propuesta or Propuesta(respuesta="Respuesta de la cadena general")
            if datos:  # lo que la cadena general habría captado de lo que dijo la persona
                from renaser_conversacion.dominio.modelos import DatoCaptado

                propuesta_final = propuesta_final.model_copy(
                    update={"datos": [DatoCaptado(campo=c, valor=v, evidencia=texto) for c, v in datos]}
                )
            self.cola.completar(turno, propuesta_final, self.motor.MODELO)
        self.turno = turno
        return propuesta

    def recorridos(self):
        with self.almacen.conexion() as conn:
            return conn.execute("SELECT * FROM recorrido ORDER BY created_at, id").fetchall()

    def devolver(self):
        """Quita la derivación a una persona para que el bot siga atendiendo."""
        with self.almacen.conexion() as conn:
            conn.execute("UPDATE conversacion SET atencion='AUTOMATICA',revision=revision+1")


def botones(propuesta) -> list[tuple[str, str]]:
    """(id, título) de los botones o filas de una propuesta interactiva."""
    contenido = getattr(propuesta, "contenido", None)
    if contenido is None:
        return []
    return [(o.id, o.title) for o in (contenido.buttons or contenido.rows or [])]
