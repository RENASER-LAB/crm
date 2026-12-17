"""La persona avisa que pagó por un enlace de afuera (Niubiz): se le dice que su pago se está confirmando.

Con un enlace externo el CRM no tiene orden ni registro, así que la captura no entra por
`MetodosDePago.captura` y caía en «no puedo leer imágenes». Aquí se reconoce y se pasa a una persona, que la
revisa a mano. NUNCA confirma el pago: solo dice que se está confirmando.

Se reconoce de dos formas, sin IA: una imagen o un documento de quien ya recibió su enlace de pago (su
recorrido está en CHECKOUT) o acaba de decir que pagó; y un texto que lo dice («ya pagué», «te mando mi
captura»).
"""

import asyncio
import re

from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.captura_pago import texto_editable
from renaser_conversacion.dominio.dia_nombrado import sin_tildes
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.pagos_metodos import TIPOS_DE_CAPTURA

MODELO = "pago-avisado-v1"
CONFIRMANDO = (
    "¡Gracias! 🙌 Estamos confirmando tu pago. Una persona del equipo lo revisa y te escribe por aquí."
)
CONFIRMANDO_SIN_CAPTURA = (
    "¡Gracias! 🙌 Estamos confirmando tu pago. Si todavía no mandaste la captura de tu comprobante, "
    "envíamela por aquí. Una persona del equipo la revisa y te escribe."
)
# Hasta cuándo una imagen suelta se toma como la captura del enlace que se le dio.
DIAS_TRAS_EL_ENLACE = 30
ULTIMOS_MENSAJES = 6  # cuántos del historial se miran para saber si acaba de decir que pagó
_MAXIMO = 400

_COMPROBANTE = r"(?:captura|comprobante|constancia|voucher|boucher|baucher|vaucher)"
_PAGO = r"(?:pago|yape|yapeo|deposito|transferencia|abono)"
_PAGUE = r"(?:pague|pagamos|yapee|yapeamos|deposite|transferi|abone)"
_DICE_QUE_PAGO = re.compile(
    rf"\bya\s+(?:(?:lo|la|le|les|te)\s+)?(?:{_PAGUE}|(?:hice|realice|efectue)\s+(?:el|mi|la|un)\s+{_PAGO})\b"
    rf"|\b(?:recien|acabo\s+de)\s+(?:{_PAGUE}|pagar|yapear|depositar|transferir|abonar"
    rf"|(?:hacer|hice)\s+(?:el|mi|la)\s+{_PAGO})\b"
    rf"|\b(?:aqui|aca|ahi|te|les?|adjunto|envio|mando|paso|mande|envie)\b.{{0,25}}\b{_COMPROBANTE}\b"
    rf"|\b(?:recibieron|vieron|confirmaron|llego)\b.{{0,20}}\b{_PAGO}\b"
)
# Lo que todavía no pasó o pregunta cómo hacerlo: eso lo contesta el flujo de siempre.
_TODAVIA_NO = re.compile(
    rf"\b(?:aun|todavia)\s+no\b|\bno\s+(?:he\s+)?(?:{_PAGUE}|pagado|pude|puedo|me\s+deja)\b"
    rf"|\b(?:cuando|una\s+vez\s+que|apenas|si)\s+(?:ya\s+)?{_PAGUE}\b"
    rf"|\b(?:a\s+donde|donde|adonde|como|a\s+que|a\s+quien)\b.{{0,30}}\b(?:{_COMPROBANTE}|{_PAGO}|pago)\b"
)

_PIDE_AYUDA = re.compile(
    r"\b(?:ayuda|ayudame|ayudeme|ayudenme|ayudarme|problemas?|error|no\s+(?:me\s+deja|puedo|pude|logro))\b"
    r".{0,40}\b(?:pago|pagos|pagar|yape|yapear|tarjeta)\b"
)
# El botón «Ayuda con mi entrada» de la landing de Experience: «ayuda con mi entrada para …». Solo con
# «con mi/la entrada» a continuación: «ayuda con el horario» o «mi entrada no llegó» siguen su camino.
_AYUDA_CON_ENTRADA = re.compile(
    r"\b(?:ayuda|ayudame|ayudeme|ayudenme|ayudarme)\b.{0,15}"
    r"\bcon\s+(?:mi|mis|la|las)\s+(?:entrada|entradas|ticket|tickets)\b"
)


def pide_ayuda_para_pagar(texto: str | None) -> bool:
    """True si no puede pagar o pide ayuda con el pago (el botón «Ayuda con el pago» de la landing)."""
    plano = " ".join(sin_tildes((texto or "").lower()).split())
    return len(plano) <= _MAXIMO and bool(_PIDE_AYUDA.search(plano) or _AYUDA_CON_ENTRADA.search(plano))


def dice_que_pago(texto: str | None) -> bool:
    """True si la persona afirma que ya pagó o que está mandando su comprobante (o pregunta si llegó)."""
    plano = " ".join(sin_tildes((texto or "").lower()).split())
    if not plano or len(plano) > _MAXIMO:
        return False
    return bool(_DICE_QUE_PAGO.search(plano)) and not _TODAVIA_NO.search(plano)


def vende_con_enlace(publicaciones: list[dict] | None) -> bool:
    """True si hay una campaña publicada de pago que no cobra el CRM (su pago se revisa a mano)."""
    for p in publicaciones or ():
        contenido = p.get("contenido") or {}
        facts = contenido.get("facts") or {}
        if (
            contenido.get("type") == "CAMPANA"
            and facts.get("acceso") == "PAGO"
            and not facts.get("cobra_el_crm")
        ):
            return True
    return False


class PagoAvisado:
    """El paso del turno que contesta a quien avisa de un pago hecho por un enlace de afuera."""

    MODELO = MODELO

    def __init__(self, almacen):
        self.almacen = almacen

    async def captura(self, turno: dict) -> Propuesta | None:
        """Una imagen o un documento que es (o parece) la captura de su pago; None si no hay señal de eso."""
        adjuntos = [e for e in turno["entradas"] if e.get("tipo") in TIPOS_DE_CAPTURA]
        if not adjuntos:
            return None
        if not self._acaba_de_decirlo(turno) and not await asyncio.to_thread(self._recibio_enlace, turno):
            return None
        texto = texto_editable(turno.get("marca"), "captura_recibida", CONFIRMANDO)
        return Propuesta(respuesta=texto, derivar=True, motivo="pago_captura_externa")

    async def texto(self, turno: dict) -> Propuesta | None:
        """«Ya pagué» o «necesito ayuda con el pago» por escrito. Va después de `MetodosDePago.atender`:
        quien debe una orden del CRM recibe ahí el estado real de su pago."""
        if not turno["entradas"]:
            return None
        ultima = turno["entradas"][-1]
        if ultima.get("tipo") != "text":
            return None
        if dice_que_pago(ultima.get("texto")):
            respuesta, motivo = CONFIRMANDO_SIN_CAPTURA, "pago_avisado"
        elif pide_ayuda_para_pagar(ultima.get("texto")):
            respuesta, motivo = menu.PERSONA, "pago_ayuda"
        else:
            return None
        if not vende_con_enlace(turno.get("publicaciones")) and not await asyncio.to_thread(
            self._recibio_enlace, turno
        ):
            return None
        return Propuesta(respuesta=respuesta, derivar=True, motivo=motivo)

    @staticmethod
    def _acaba_de_decirlo(turno: dict) -> bool:
        if not vende_con_enlace(turno.get("publicaciones")):
            return False
        recientes = [
            m for m in (turno.get("historial") or [])[-ULTIMOS_MENSAJES:] if m.get("direccion") == "ENTRANTE"
        ]
        return any(dice_que_pago(m.get("texto")) for m in [*recientes, *turno["entradas"]])

    def _recibio_enlace(self, turno: dict) -> bool:
        """Su recorrido de pago llegó al paso del enlace (CHECKOUT) y todavía no tiene el pago confirmado."""
        with self.almacen.conexion() as conn:
            return (
                conn.execute(
                    """SELECT 1 FROM recorrido r JOIN recorrido_version v USING(campana_id, version)
                    WHERE r.conversacion_id=%s AND v.tipo='PAGADO' AND r.estado_canonico='CHECKOUT'
                    AND r.actualizado_en > now() - make_interval(days => %s) LIMIT 1""",
                    (turno["id"], DIAS_TRAS_EL_ENLACE),
                ).fetchone()
                is not None
            )
