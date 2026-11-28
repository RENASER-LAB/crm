"""El acceso de quien pagó (spec 042, R21): el grupo de la campaña, que elige el código, no el modelo.

Función pura: recibe el selector ya armado con lo publicado y lo ya enviado, y decide qué se manda. El worker
de pagos solo la encola cuando el CRM confirma el pago, llegue como llegue.
"""

from renaser_conversacion.dominio.captura_pago import texto_editable
from renaser_conversacion.dominio.grupos import Eleccion, SelectorTurno, texto_enlace
from renaser_conversacion.dominio.modelos import Propuesta


def propuesta(selector: SelectorTurno, *, de_pago: bool, marca: dict | None = None) -> Propuesta | None:
    """El enlace del grupo de la campaña del pago; `None` si es gratuito, la campaña no tiene grupo o ya se
    le mandó (nunca se repite)."""
    grupo = selector.grupo_campana if de_pago else None
    if grupo is None:
        return None
    eleccion = Eleccion(
        "ENLACE", grupo.enlace, grupo.nombre, grupo.id, selector.origen_campana, selector.campana_id
    )
    if selector.ya_enviado(eleccion):
        return None
    propio = texto_editable(marca, "acceso_vip", "")
    texto = f"{propio}\n{grupo.enlace}" if propio else texto_enlace(eleccion)
    return Propuesta(respuesta=texto, motivo="acceso_vip", efecto_grupo=eleccion.efecto())
