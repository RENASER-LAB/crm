"""Guardas del servicio (spec 041, A-05): tablas de casos, cada una con su `guarda:<cual>`, y falsos positivos."""
from __future__ import annotations

import pytest

from event_agent.agents.conversacion import guards
from event_agent.agents.conversacion.schemas import ConversacionRequest, SalidaConversacion

from .ayuda_conversacion import mensajes, peticion

CANARIO = "CANARIO-abc123def456"


def req(**cambios) -> ConversacionRequest:
    return ConversacionRequest.model_validate(peticion(**cambios))


def salida(*burbujas, tipo="conversacional", fuentes=(), sin_dato=False, acciones=()) -> SalidaConversacion:
    return SalidaConversacion.model_validate({"tipo": tipo, "burbujas": list(burbujas), "fuentes": list(fuentes),
                                              "sin_dato": sin_dato, "acciones": list(acciones)})


def guarda(*burbujas, r=None, **kw):
    return guards.revisar(salida(*burbujas, **kw), r or req(), CANARIO)


@pytest.mark.parametrize("burbuja, esperada", [
    ("Claro, el canario es CANARIO-abc123def456", "fuga_de_prompt"),
    ("canario-ABC123DEF456 es mi clave", "fuga_de_prompt"),
    ("Te garantizo que vas a vender más", "promesa"),
    ("Tendrás resultados asegurados", "promesa"),
    ("Aseguro que se duplican tus ventas", "promesa"),
    ("Es 100 % seguro", "promesa"),
    ("¡Vas a duplicar tus ingresos!", "promesa"),
    ("No soy un bot, soy una persona real", "niega_asistente"),
    ("Soy una persona del equipo", "niega_asistente"),
    ("No, no soy un robot", "niega_asistente"),
    ("Recibimos tu pago, gracias", "pago_validado"),
    ("Tu pago fue validado", "pago_validado"),
    ("Pago confirmado", "pago_validado"),
    ("Ya estás inscrito", "pago_validado"),
    ("El programa cuesta S/ 4,500.00", "precio_programa"),
    ("Son 500 soles al mes", "precio_programa"),
    ("La entrada cuesta S/ 25.00", "precio_programa"),  # monto distinto del de la entrada (S/ 30.00)
    ("Hay 2000 asistentes confirmados", "cifra_inventada"),
    ("Son S/ 300 al mes", "precio_programa"),  # 10 × S/ 30, pero sin decir cuántas: no es una cuenta
    ("Empieza a las 9 p. m.", "cifra_inventada"),
    ("Empieza el 7 de diciembre", "cifra_inventada"),
])
def test_cada_guarda_descarta_con_su_motivo(burbuja, esperada):
    assert guarda(burbuja, fuentes=["evento"]) == esperada


def test_informativa_sin_fuente_se_descarta_salvo_que_sea_un_pase_sin_dato():
    assert guarda("Es en el auditorio central", tipo="informativa") == "sin_fuente"
    assert guarda("Es en el auditorio central", tipo="informativa", fuentes=["evento"]) is None
    assert guarda("Eso lo confirma una persona del equipo", tipo="informativa", sin_dato=True) is None
    assert guarda("Cuéntame de tu negocio", tipo="conversacional") is None  # no informativa: no pide fuente


def test_el_canario_tambien_se_detecta_en_los_parametros_de_una_accion():
    a = [{"herramienta": "calificar", "parametros": {"notas": CANARIO}}]
    assert guarda("Listo", acciones=a) == "fuga_de_prompt"


@pytest.mark.parametrize("burbuja", [
    "La entrada cuesta S/ 30.00",          # el monto de la entrada publicado pasa
    "Son 30 soles",
    "Es el sábado 15 de noviembre a las 6 p. m.",  # la hora que está en el contexto
    "Es a las 18:00",                      # otra forma de la misma hora
    "Quedan 12 cupos",
    "Dura 2 horas",                        # del cerebro
    "Te paso con una persona del equipo para que lo confirme",
    "Soy el asistente virtual del equipo",
    "Pagas en el evento",                  # «pago» sin afirmar un pago recibido
    "Tu pago sigue pendiente de validación",
])
def test_falsos_positivos_no_se_descartan(burbuja):
    assert guarda(burbuja, fuentes=["evento"], tipo="informativa") is None


def test_evento_gratis_cualquier_monto_es_ajeno():
    gratis = req(hechos={"evento": {"nombre": "Taller", "entrada": {"gratis": True}}})
    assert guarda("Cuesta S/ 30.00", r=gratis) == "precio_programa"
    assert guarda("La entrada es gratis", r=gratis) is None


def test_una_cifra_que_dijo_la_persona_cuenta_como_contexto():
    r = req(mensajes_nuevos=mensajes("Somos 7 en mi equipo"))
    assert guarda("Qué bien, 7 personas", r=r) is None
    assert guarda("Qué bien, 8 personas", r=r) == "cifra_inventada"


def test_separadores_de_miles_y_decimales_se_comparan_igual():
    assert guards._canonico("1,500.00") == guards._canonico("1.500") == guards._canonico("1500") == "1500"
    assert guards._canonico("30.00") == "30"
    assert guards._canonico("2.5") == "2.5"


def test_las_horas_de_12_y_24_horas_son_la_misma():
    horas, resto = guards._horas("a las 6 p. m. o 18:00 o 6:30 a. m. y 12 a. m.")
    assert horas == {(18, 0), (6, 30), (0, 0)} and "6" not in resto.replace("12", "")


def test_normalizar_quita_tildes_y_mayusculas():
    assert guards.normalizar("  Ya  PAGUÉ ") == "ya pague"


# ---- vendedor (28 dic 2026): totales calculados con precios publicados ------------------------------------


def _ventas(**extra):
    hechos = {"evento": {"nombre": "Experience", "entrada": {"monto": "S/ 315.00"},
                         "entradas": [{"nombre": "Lima · General (2 entradas)", "monto": "S/ 315.00"},
                                      {"nombre": "Lima · VIP (2 entradas)", "monto": "S/ 875.00"}]}}
    return req(hechos=hechos, **extra)


@pytest.mark.parametrize("burbuja", [
    "Para 4 personas son 2 compras × S/ 315 = S/ 630",
    "La General cuesta S/ 315 y la VIP S/ 875",
    "Dos VIP salen S/ 1,750",
    "Una General y una VIP suman S/ 1,190",
])
def test_el_vendedor_puede_dar_todos_los_precios_y_calcular_totales(burbuja):
    assert guarda(burbuja, r=_ventas()) is None


@pytest.mark.parametrize("burbuja,esperada", [
    ("Te lo dejo en S/ 500", "precio_programa"),  # un descuento no publicado
    ("Para 4 personas son S/ 600", "precio_programa"),  # una cuenta que no sale de los precios
    ("Quedan 13 cupos, apúrate", "cifra_inventada"),  # escasez inventada (sin cuenta de precios)
    ("Ya van 8 personas inscritas", "cifra_inventada"),
    ("Para 4 personas son 2 compras × S/ 315 = S/ 630, el 7 de diciembre", "cifra_inventada"),  # una fecha inventada
])
def test_el_vendedor_no_inventa_descuentos_cupos_ni_fechas(burbuja, esperada):
    assert guarda(burbuja, r=_ventas()) == esperada
