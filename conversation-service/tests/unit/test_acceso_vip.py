"""B-10 (spec 042, FR-19, FR-23): qué acceso recibe quien pagó. Pura."""

from renaser_conversacion.dominio.acceso_vip import propuesta
from renaser_conversacion.dominio.grupos import Grupo, SelectorTurno

ENLACE = "https://chat.whatsapp.com/VipDeEnsayo"
GRUPO = Grupo("g1", "VIP de ensayo", ENLACE, frozenset())


def selector(con_grupo=True, enviados=frozenset()):
    hechos = {"grupo_whatsapp_id": "g1" if con_grupo else None}
    return SelectorTurno([GRUPO], "", "c1", hechos, enviados=enviados)


def test_el_grupo_de_la_campana_sale_con_su_enlace_y_se_anota_el_envio():
    p = propuesta(selector(), de_pago=True)
    assert ENLACE in p.respuesta and p.efecto_grupo["envio"]["enlace"] == ENLACE
    assert p.efecto_grupo["envio"]["campana_id"] == "c1"


def test_ya_enviado_sin_grupo_o_gratuito_no_hay_acceso():
    assert propuesta(selector(enviados=frozenset({ENLACE})), de_pago=True) is None
    assert propuesta(selector(con_grupo=False), de_pago=True) is None
    assert propuesta(selector(), de_pago=False) is None


def test_el_texto_editable_acompana_al_enlace():
    marca = {"nombre": "M", "agente": {"textos": {"acceso_vip": "Tu grupo, {marca}:"}}}
    assert propuesta(selector(), de_pago=True, marca=marca).respuesta == f"Tu grupo, M:\n{ENLACE}"
