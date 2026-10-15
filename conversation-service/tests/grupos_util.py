"""Un bot con grupos de WhatsApp publicados y una persona que escribe (spec 013).

Usa la cadena de turnos real (`Turnos`) con el canal falso: lo que se verifica es lo que saldría por WhatsApp.
"""

from uuid import uuid4

from conftest import entrada
from recorridos_util import Mundo, publicar

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.modelos import Entrada, ahora
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.turnos import Turnos

AQP = "https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX"
CUSCO = "https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7"
FUERA = "https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj"
GENERAL = "https://chat.whatsapp.com/PruebaLocal1234567890"

G_AQP, G_CUSCO, G_FUERA = (str(uuid4()) for _ in range(3))


def catalogo(*, aqp=True, cusco=True, fuera=True, extra=()):
    grupos = []
    if aqp:
        grupos.append(
            {
                "id": G_AQP,
                "nombre": "Arequipa",
                "enlace": AQP,
                "ciudades": ["arequipa", "cayma"],
                "fuera_del_peru": False,
            }
        )
    if cusco:
        grupos.append(
            {
                "id": G_CUSCO,
                "nombre": "Cusco",
                "enlace": CUSCO,
                "ciudades": ["cusco", "cuzco"],
                "fuera_del_peru": False,
            }
        )
    if fuera:
        grupos.append(
            {
                "id": G_FUERA,
                "nombre": "Fuera del Perú",
                "enlace": FUERA,
                "ciudades": [],
                "fuera_del_peru": True,
            }
        )
    grupos.extend(extra)
    return {"grupos": grupos}


class Charla:
    """Una persona hablando con el bot. `decir` devuelve lo que el bot le contestó (el contenido enviado)."""

    def __init__(self, almacen, cuenta, remitente="51999999001"):
        self.almacen, self.cuenta, self.remitente = almacen, cuenta, remitente
        almacen.settings.grupo_whatsapp_url = GENERAL
        self.canal = MetaFake()
        self.turnos = Turnos(almacen, Coordinador(almacen.settings))
        self.mundo = Mundo(almacen, cuenta)
        self.n = 0

    # -- lo que publica el CRM
    def publicar_catalogo(self, hechos=None, revision=1):
        publicar(
            self.almacen,
            self.cuenta["ambito"],
            "crm",
            "grupos:catalogo",
            "GRUPOS",
            hechos or catalogo(),
            revision=revision,
            respuesta="Grupos de WhatsApp.",
        )

    def campana(self, codigo, ciudad, grupo=None, origen="CAMPANA", definicion=None):
        extra = {"grupo_whatsapp_id": grupo, "grupo_origen": origen} if grupo else {}
        campana_id = self.mundo.campana(codigo=codigo, ciudad=ciudad, definicion=definicion, **extra)
        return campana_id

    # -- la persona
    async def decir(self, texto="", boton=None, titulo=None):
        self.n += 1
        if boton:
            contenido = {
                "interactive": {"type": "button_reply", "button_reply": {"id": boton, "title": titulo or "x"}}
            }
        else:
            contenido = {"text": {"body": texto}}
        self.almacen.ingresar(
            [
                Entrada(
                    cuenta_externa="111",
                    provider_message_id=f"g{uuid4().hex[:10]}{self.n}",
                    remitente=self.remitente,
                    tipo="interactive" if boton else "text",
                    texto=(titulo or "x") if boton else texto,
                    timestamp=ahora().replace(microsecond=0),
                    contenido=contenido,
                )
            ]
        )
        assert await self.turnos.una_vez()
        assert Despachador(self.almacen, self.canal).una_vez()
        return list(self.canal.enviados.values())[-1]

    # -- lo que quedó
    def ciudades(self):
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                "SELECT valor FROM observacion WHERE campo='ciudad' ORDER BY created_at, id"
            ).fetchall()
        return [f["valor"] for f in filas]

    def envios(self):
        with self.almacen.conexion() as conn:
            return [
                (f["enlace"], f["motivo"])
                for f in conn.execute(
                    "SELECT enlace,motivo FROM grupo_whatsapp_envio ORDER BY created_at, id"
                ).fetchall()
            ]

    def modelos(self):
        with self.almacen.conexion() as conn:
            return [
                m["modelo"]
                for m in conn.execute("SELECT modelo FROM ejecucion_ia ORDER BY created_at").fetchall()
            ]


def texto_de(enviado: dict) -> str:
    return enviado.get("body") or enviado.get("text") or ""


def opciones_de(enviado: dict) -> list[tuple[str, str]]:
    return [(o["id"], o["title"]) for o in (enviado.get("buttons") or enviado.get("rows") or [])]


def enlaces_en(enviado: dict) -> list[str]:
    import re

    return re.findall(r"https://chat\.whatsapp\.com/\S+", texto_de(enviado))


__all__ = ["entrada", "Charla", "catalogo", "texto_de", "opciones_de", "enlaces_en"]
