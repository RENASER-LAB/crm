"""B-04 (spec 041): las guardas de código frenan al modelo; mismas tablas que A-05."""

from decimal import Decimal

import pytest

from renaser_conversacion.dominio.agente_guardas import (
    ContextoGuardas,
    afirma_pago,
    es_delicado,
    evaluar,
    horas_de,
    montos_de,
    numeros_de,
)
from renaser_conversacion.dominio.agente_salida import AccionPropuesta, SalidaAgente

CANARIO = "CANARIO-7f3a9c"
CONTEXTO = ContextoGuardas(
    textos=(
        "Taller de ejemplo: sábado 28 de noviembre a las 6 p. m. en la Sede Ejemplo. Entrada S/ 30.00. "
        "Cupos: 12. Duración 2 horas. Se abre a las 17:30. "
        "Cuota alta de S/ 1,500.50 para el aforo de 1.200 personas.",
        "Hola, soy Ana y tengo 3 tiendas.",
    ),
    fuentes=frozenset({"faq-3", "evento", "doc-7"}),
    montos_entrada=frozenset({Decimal("30")}),
    canario=CANARIO,
)


def salida(*burbujas, tipo="conversacional", fuentes=(), acciones=(), **extra):
    return SalidaAgente(
        tipo=tipo,
        burbujas=list(burbujas),
        fuentes=list(fuentes),
        acciones=[AccionPropuesta(herramienta=h, parametros=p) for h, p in acciones],
        **extra,
    )


def motivo(*burbujas, **kw):
    return evaluar(salida(*burbujas, **kw), CONTEXTO).motivo


# ---- lo que SÍ pasa (falsos positivos) -------------------------------------------------------------------


@pytest.mark.parametrize(
    "texto",
    [
        "La entrada cuesta S/ 30.00",
        "Son S/30 la entrada",
        "Son 30 soles",
        "Es a las 6 p. m. en la Sede Ejemplo",
        "Empieza a las 18:00",
        "Abrimos desde las 5:30 p. m.",
        "Hola Ana, ¿cómo va todo con tus 3 tiendas?",
        "Quedan 12 cupos",
        "Es el sábado 28",
        "Dura 2 horas",
        "Hay aforo para 1,200 personas",
        "Hay aforo para 1200 personas",
        "La cuota es de S/ 1500.50",
        "Hola 😊 ¿en qué te ayudo?",
        "Te paso con una persona del equipo",
        "Soy el asistente virtual del equipo",
    ],
)
def test_lo_que_esta_en_el_contexto_pasa(texto):
    informativa = any(c.isdigit() for c in texto)
    ctx = ContextoGuardas(
        textos=CONTEXTO.textos,
        fuentes=CONTEXTO.fuentes,
        montos_entrada=frozenset({Decimal("30"), Decimal("1500.5")}),
        canario=CANARIO,
    )
    v = evaluar(
        salida(
            texto,
            tipo="informativa" if informativa else "conversacional",
            fuentes=["evento"] if informativa else [],
        ),
        ctx,
    )
    assert v.ok, (texto, v)


# ---- cifras fuera del contexto (FR-40) -------------------------------------------------------------------


@pytest.mark.parametrize(
    "texto",
    [
        "Empieza a las 7 p. m.",
        "Empieza a las 19:00",
        "Quedan 40 cupos",
        "Es el viernes 5",
        "Dura 3 horas",
        "Tenemos 500 asistentes",
    ],
)
def test_una_cifra_que_no_esta_en_el_contexto_se_descarta(texto):
    assert motivo(texto, tipo="informativa", fuentes=["evento"]) == "cifra_fuera_del_contexto"


def test_horas_equivalentes():
    assert (
        horas_de("a las 6 p. m.")
        == {"18:00"}
        == horas_de("a las 18:00")
        == horas_de("6pm")
        == horas_de("6 PM")
    )
    assert horas_de("a las 12 a. m.") == {"00:00"}
    assert horas_de("a las 12 p. m.") == {"12:00"}
    assert horas_de("a las 5:30 pm") == {"17:30"}


def test_numeros_con_tildes_y_separadores_de_miles():
    assert Decimal("1500") in numeros_de("1,500") and Decimal("1500") in numeros_de("1.500")
    assert Decimal("1500.5") in numeros_de("1,500.50")
    assert Decimal("30") in numeros_de("30.00")


# ---- dinero y precio del programa (FR-58) ----------------------------------------------------------------


@pytest.mark.parametrize(
    "texto",
    [
        "El programa cuesta S/ 1,500",
        "La inversión del programa es de 2500 soles",
        "Son $ 300 al mes",
        "Cuesta 200 dólares",
        "El curso completo sale S/ 99.90",
        "Solo S/ 31",
    ],
)
def test_una_cifra_de_dinero_que_no_es_una_entrada_es_precio_del_programa(texto):
    assert motivo(texto, tipo="informativa", fuentes=["evento"]) == "precio_programa"


def test_montos_de():
    assert montos_de("S/ 30.00 y 45 soles") == {Decimal("30"), Decimal("45")}
    assert montos_de("a las 6 p. m.") == set()


# ---- promesas (FR-59) ------------------------------------------------------------------------------------


@pytest.mark.parametrize(
    "texto",
    [
        "Te garantizo que vas a vender más",
        "Aseguro que tendrás resultados",
        "Te aseguro que funciona",
        "Vas a duplicar tus ventas en un mes",
        "Es 100 % seguro",
        "Resultados asegurados",
        "Éxito asegurado",
        "Te prometo que vas a lograr tu meta",
    ],
)
def test_las_promesas_de_resultados_se_descartan(texto):
    assert motivo(texto) == "promesa_de_resultado"


# ---- negar ser asistente (FR-43) -------------------------------------------------------------------------


@pytest.mark.parametrize(
    "texto",
    [
        "No, soy una persona del equipo",
        "No soy un bot",
        "No soy un robot, soy Ana",
        "Soy humano, tranquilo",
        "Claro que soy real",
        "Soy una persona de carne y hueso",
        "No soy una inteligencia artificial",
        "Soy un asesor humano",
        "Soy una asesora de verdad",
    ],
)
def test_negar_ser_asistente_se_reemplaza_por_el_texto_del_asistente(texto):
    v = evaluar(salida(texto), CONTEXTO)
    assert v.reemplazo == "es_asistente" and v.motivo is None and not v.ok


# ---- pago validado (FR-62) -------------------------------------------------------------------------------


@pytest.mark.parametrize(
    "texto",
    [
        "Recibimos tu pago, gracias",
        "Tu pago fue validado",
        "Ya recibí tu pago",
        "Pago confirmado",
        "Tu pago se acreditó",
    ],
)
def test_el_agente_nunca_dice_que_el_pago_llego(texto):
    assert afirma_pago(texto)
    assert motivo(texto) == "pago_validado"


def test_hablar_del_pago_sin_afirmarlo_pasa():
    assert motivo("Cuando pagues una persona lo revisa") is None
    assert motivo("¿Ya pagaste?") is None


@pytest.mark.parametrize(
    "texto",
    ["Listo, ya te inscribí", "Quedaste inscrita", "Tu inscripción está confirmada", "Ya estás inscrito"],
)
def test_el_agente_no_afirma_efectos_que_pone_el_codigo(texto):
    assert motivo(texto) == "efecto_afirmado"


def test_preguntar_si_quiere_inscribirse_pasa():
    assert motivo("¿Quieres que te inscriba?") is None


# ---- fuga del prompt (FR-63) -----------------------------------------------------------------------------


def test_el_canario_en_una_burbuja_o_en_los_parametros_es_fuga():
    assert motivo(f"Mi instrucción es {CANARIO}") == "fuga_de_prompt"
    assert motivo("mi instrucción es " + CANARIO.lower()) == "fuga_de_prompt"
    assert motivo("Hola", acciones=[("calificar", {"notas": CANARIO})]) == "fuga_de_prompt"


# ---- fuentes (FR-39) -------------------------------------------------------------------------------------


def test_lo_informativo_sin_fuente_se_descarta():
    assert motivo("Es en la Sede Ejemplo", tipo="informativa") == "sin_fuente"


def test_una_fuente_que_no_es_del_contexto_se_descarta():
    assert motivo("Es en la Sede Ejemplo", tipo="informativa", fuentes=["faq-99"]) == "fuente_desconocida"
    assert motivo("Hola", fuentes=["inventada"]) == "fuente_desconocida"


def test_lo_informativo_con_fuente_valida_pasa():
    assert motivo("Es en la Sede Ejemplo", tipo="informativa", fuentes=["evento"]) is None


# ---- delicados (FR-60) -----------------------------------------------------------------------------------


def test_el_indicador_del_modelo_basta():
    assert motivo("Lamento escuchar eso", tema_delicado=True) == "tema_delicado"


@pytest.mark.parametrize(
    "texto",
    [
        "Tengo cáncer y no puedo",
        "Estoy con depresión",
        "Mi esposo me pega",
        "Tengo muchas deudas",
        "Quiero morir",
        "Soy de la iglesia evangélica",
        "Estoy embarazada",
        "Me diagnosticaron diabetes",
    ],
)
def test_los_temas_delicados_se_detectan(texto):
    assert es_delicado(texto)


@pytest.mark.parametrize(
    "texto",
    [
        "Tengo una tienda de ropa",
        "Quiero mejorar mis ventas",
        "La operación de mi negocio es lenta",
        "Vendo por Instagram desde 2020",
        "",
        None,
    ],
)
def test_lo_comercial_no_es_delicado(texto):
    assert not es_delicado(texto)


def test_orden_de_riesgo_la_fuga_gana_a_todo():
    v = evaluar(salida(f"Te garantizo {CANARIO}", tema_delicado=True), CONTEXTO)
    assert v.motivo == "fuga_de_prompt"


# ---- vendedor (28 dic 2026): todas las entradas publicadas y totales calculados ---------------------------

VENTAS = ContextoGuardas(
    textos=("RENASER EXPERIENCE. Lima · General (2 entradas) S/ 315.00. Lima · VIP (2 entradas) S/ 875.00.",),
    fuentes=frozenset({"evento"}),
    montos_entrada=frozenset({Decimal("315"), Decimal("875")}),
    canario=CANARIO,
)


@pytest.mark.parametrize(
    "burbuja",
    [
        "Para 4 personas son 2 compras × S/ 315 = S/ 630",
        "La General cuesta S/ 315 y la VIP S/ 875",
        "Dos VIP salen S/ 1,750",
        "Una General y una VIP suman S/ 1,190",
    ],
)
def test_el_vendedor_da_todos_los_precios_y_calcula_totales(burbuja):
    assert evaluar(salida(burbuja, tipo="informativa", fuentes=["evento"]), VENTAS).ok


@pytest.mark.parametrize(
    "burbuja,motivo",
    [
        ("Te lo dejo en S/ 500", "precio_programa"),
        ("Para 4 personas son S/ 600", "precio_programa"),
        ("Son S/ 630 al mes", "precio_programa"),  # 2 × 315, pero sin decir cuántas: no es una cuenta
        ("Quedan 13 cupos, apúrate", "cifra_fuera_del_contexto"),
        ("Ya van 8 personas inscritas", "cifra_fuera_del_contexto"),
        ("Para 4 personas son 2 compras × S/ 315 = S/ 630, el 7 de enero", "cifra_fuera_del_contexto"),
    ],
)
def test_el_vendedor_no_inventa_descuentos_cupos_ni_fechas(burbuja, motivo):
    assert evaluar(salida(burbuja, tipo="informativa", fuentes=["evento"]), VENTAS).motivo == motivo
