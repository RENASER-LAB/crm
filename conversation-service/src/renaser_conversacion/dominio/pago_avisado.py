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
from datetime import timedelta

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


_CONSULTA = re.compile(
    r"\b(?:(?:tipos?|formas?|medios?|metodos?|opciones?) (?:de|para) pag(?:os?|ar)"
    r"|(?:como|donde) (?:puedo )?pag(?:o|ar)|(?:quiero|deseo|quisiera) pagar"
    r"|(?:ayuda|ayudame|ayudarme|ayudas) (?:con (?:el |mi )?pago|(?:a |para )?pagar))\b"
)
_DIFICULTAD = re.compile(
    r"\b(?:error|problemas?|rechaz\w*|fall\w*|no (?:quiero|deseo|puedo|pude|logro|me deja|funciona|pasa)"
    r"|asesor\w*|persona|humano|alguien|equipo|agente|comprobante|captura|voucher|reembolso)\b"
)
_SEGUIMIENTO = re.compile(r"(?:hola )?(?:mas )?(?:info|informacion|detalles)(?: por favor| porfa)?")


def texto_previo_reciente(turno: dict) -> str:
    """El historial incluye la entrada actual. Solo se conserva el último texto de esta persona."""
    ultima = turno["entradas"][-1]
    anterior = next(
        (
            m
            for m in reversed(turno.get("historial", []))
            if m["direccion"] == "ENTRANTE" and m.get("secuencia", 0) < ultima.get("secuencia", 0)
        ),
        None,
    )
    if not anterior or anterior.get("tipo") != "text":
        return ""
    lapso = ultima["occurred_at"] - anterior["occurred_at"]
    if not timedelta(0) <= lapso <= timedelta(minutes=15):
        return ""
    return anterior.get("texto") or ""


def consulta_de_metodos(turno: dict) -> str | None:
    """Conserva la pregunta inmediatamente anterior si solo añadió «más información».

    El historial vivo incluye las entradas del turno. No se reutiliza otra conversación, un tema
    intermedio ni un pedido antiguo. El envío de un comprobante y los problemas reales tienen prioridad.
    """
    ultima = turno["entradas"][-1]
    if ultima.get("tipo") != "text":
        return None
    texto = ultima.get("texto") or ""
    if _SEGUIMIENTO.fullmatch(" ".join(re.findall(r"[a-z0-9]+", sin_tildes(texto.lower())))):
        texto = texto_previo_reciente(turno)
    plano = " ".join(sin_tildes(texto.lower()).split())
    if len(plano) > _MAXIMO or not _CONSULTA.search(plano):
        return None
    if _DIFICULTAD.search(plano) or dice_que_pago(texto):
        return None
    # Si llegan juntos «ya pagué» o «no puedo pagar» y una pregunta, prevalece la incidencia.
    for entrada in turno["entradas"][:-1]:
        if entrada.get("tipo") != "text":
            continue
        previo = entrada.get("texto") or ""
        if dice_que_pago(previo) or (
            pide_ayuda_para_pagar(previo) and _DIFICULTAD.search(sin_tildes(previo.lower()))
        ):
            return None
    return texto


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
        textos = [e.get("texto") for e in turno["entradas"] if e.get("tipo") == "text"]
        if any(map(dice_que_pago, textos)):
            respuesta, motivo = CONFIRMANDO_SIN_CAPTURA, "pago_avisado"
        elif any(map(pide_ayuda_para_pagar, textos)):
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
