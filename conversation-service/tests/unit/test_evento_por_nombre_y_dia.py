"""Con varios eventos, lo que la persona nombra (el evento o un día) decide a cuál va (spec 021). Sin base."""

from datetime import timedelta

from test_oferta_de_dias import _CRM, CONSENTIMIENTO, _Almacen, evento, ids, mensaje, ofrecer

from renaser_conversacion.dominio.dia_nombrado import MESES, SEMANA, fecha_en_lima
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.operaciones import HerramientasNegocio


def dia_dentro_de(dias: int) -> str:
    """El día de la semana de dentro de `dias` días, como lo escribiría la persona."""
    return SEMANA[fecha_en_lima(ahora() + timedelta(days=dias)).weekday()]


def evento_con(nombre, slug, desde, cuantos):
    """Un evento de `cuantos` días seguidos que empiezan dentro de `desde` días."""
    pub, evento_id, dias = evento(cuantos, inicio=desde)
    pub["contenido"]["facts"]["nombre"] = nombre
    pub["contenido"]["facts"]["slug"] = slug
    pub["contenido"]["respuesta"] = nombre
    return pub, dias


def turno_con(publicaciones, texto, nombre="Ana Torres"):
    entradas = [mensaje(texto)]
    return {
        "id": "c",
        "ambito": "ambito",
        "cuenta_id": "cuenta",
        "entradas": entradas,
        "publicaciones": publicaciones,
        "historial": entradas,
        "_nombre": nombre,
    }


def herramientas():
    h = HerramientasNegocio(_Almacen(), _CRM())
    h._nombre_literal = staticmethod(lambda entradas, permitir: ("Ana Pérez", "me llamo Ana Pérez"))
    return h


def cinco_eventos():
    finanzas, dias_finanzas = evento_con("Encuentro de Finanzas", "finanzas-26", 10, 3)
    retiro, dias_retiro = evento_con("Retiro de silencio", "retiro-26", 20, 2)
    otros = [evento_con(f"Taller de liderazgo {n}", f"lid{n}-26", 30 + n * 5, 1)[0] for n in range(3)]
    return finanzas, retiro, otros, dias_finanzas, dias_retiro


def test_con_cinco_eventos_el_de_finanzas_va_directo_a_ese_evento():
    finanzas, retiro, otros, _, _ = cinco_eventos()

    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], "quiero inscribirme al de finanzas"))

    assert all(i.endswith(f"{finanzas['id']}") or str(finanzas["id"]) in i for i in ids(p.contenido))
    assert "Encuentro de Finanzas" in p.contenido.body and CONSENTIMIENTO in p.contenido.body


def test_el_retiro_va_directo_al_retiro():
    finanzas, retiro, otros, _, _ = cinco_eventos()

    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], "me inscribo al retiro"))

    assert "Retiro de silencio" in p.contenido.body
    assert all(str(retiro["id"]) in i for i in ids(p.contenido))


def test_si_el_texto_nombra_dos_eventos_el_menu_trae_solo_esos():
    finanzas, retiro, otros, _, _ = cinco_eventos()

    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], "quiero ir al de finanzas o al retiro"))

    assert ids(p.contenido) == [f"evento:{finanzas['id']}", f"evento:{retiro['id']}"]


def test_un_evento_que_no_se_reconoce_deja_el_menu_completo():
    finanzas, retiro, otros, _, _ = cinco_eventos()

    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], "quiero inscribirme"))

    assert len(p.contenido.rows) == 5


def test_el_dia_que_solo_tiene_un_evento_va_directo_a_ese_evento_con_ese_dia():
    finanzas, retiro, otros, dias_finanzas, _ = cinco_eventos()
    # El primer día de finanzas (dentro de 10 días) no existe en ningún otro evento.
    texto = f"quiero ir el {dia_dentro_de(10)}"

    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], texto))

    assert ids(p.contenido) == [
        f"inscribir:{finanzas['id']}:{dias_finanzas[0]}",
        f"evento:{finanzas['id']}:lista",
    ]


def test_el_dia_que_tienen_varios_eventos_da_un_menu_solo_con_esos():
    # Dos eventos que coinciden en el mismo día (dentro de 12 días) y uno que no.
    a, _ = evento_con("Encuentro de Finanzas", "finanzas-26", 12, 2)
    b, _ = evento_con("Retiro de silencio", "retiro-26", 12, 1)
    c, _ = evento_con("Taller de liderazgo", "lid-26", 30, 1)

    p = ofrecer(herramientas(), turno_con([a, b, c], f"quiero ir el {dia_dentro_de(12)}"))

    assert ids(p.contenido) == [f"evento:{a['id']}", f"evento:{b['id']}"]


def test_un_dia_que_ningun_evento_tiene_deja_el_menu_completo():
    finanzas, retiro, otros, _, _ = cinco_eventos()

    # Dentro de 25 días no hay ninguno (10-12, 20-21, 30, 35 y 40). Una fecha fija («el 31 de diciembre»)
    # caía en un taller cuando hoy + 40 era ese día y el test fallaba según la fecha.
    libre = fecha_en_lima(ahora() + timedelta(days=25))
    texto = f"quiero ir el {libre.day} de {MESES[libre.month - 1]}"
    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], texto))

    assert len(p.contenido.rows) == 5


def test_nombrar_el_evento_manda_sobre_el_dia():
    finanzas, retiro, otros, _, dias_retiro = cinco_eventos()
    # El día es del retiro, pero la persona dijo «el de finanzas»: gana el evento nombrado.
    texto = f"el de finanzas, el {dia_dentro_de(21)}"

    p = ofrecer(herramientas(), turno_con([finanzas, retiro, *otros], texto))

    assert "Encuentro de Finanzas" in p.contenido.body
