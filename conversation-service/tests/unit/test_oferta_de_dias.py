"""Oferta de inscripción por día (spec 020): botones, lista y «sumar un día». Sin base ni red."""

from contextlib import contextmanager
from datetime import timedelta
from types import SimpleNamespace
from uuid import uuid4

import pytest

from renaser_conversacion.dominio.dia_nombrado import SEMANA, fecha_en_lima
from renaser_conversacion.dominio.modelos import ahora
from renaser_conversacion.dominio.operaciones import HerramientasNegocio, PropuestaInteractiva

CONSENTIMIENTO = "Autorizo a RENASER a enviarme mi entrada y recordatorios por WhatsApp."


class _Resultado:
    def fetchone(self):
        return {"?column?": 1}


class _Almacen:
    settings = SimpleNamespace(lease_seconds=60)

    @contextmanager
    def conexion(self):
        yield SimpleNamespace(execute=lambda *a, **k: _Resultado())


class _CRM:
    def __init__(self, registros=()):
        self.cuentas = frozenset({"cuenta"})
        self.items = list(registros)

    async def resolver_identidad(self, peticion):
        return SimpleNamespace(estado="VINCULADA")

    async def registros(self, identidad, limit=50, cursor=None):
        return {"items": self.items, "next_cursor": None}


def evento(n_dias, inicio=10, cierre_min=60, consentimiento=CONSENTIMIENTO):
    """Publicación con `n_dias` días consecutivos que empiezan dentro de `inicio` días."""
    evento_id, dias = uuid4(), [uuid4() for _ in range(n_dias)]
    facts = {
        "evento_id": str(evento_id),
        "slug": "diario-26",
        "nombre": "Encuentro diario",
        "cierre_registro_min": cierre_min,
        "consentimiento": {"texto": consentimiento, "version": "v1"},
        "dias": [
            {
                "dia_id": str(d),
                "fecha": fecha_en_lima(ahora() + timedelta(days=inicio + i)).isoformat(),
                "inicio_utc": (ahora() + timedelta(days=inicio + i)).isoformat(),
            }
            for i, d in enumerate(dias)
        ],
    }
    publicacion = {"id": uuid4(), "contenido": {"type": "EVENTO", "respuesta": "Encuentro", "facts": facts}}
    return publicacion, evento_id, dias


def turno(publicacion, texto=""):
    entradas = [{"tipo": "text", "texto": texto}] if texto else []
    return {
        "id": uuid4(),
        "cuenta_id": "cuenta",
        "entradas": entradas,
        "publicaciones": [publicacion],
        "historial": [],
    }


@pytest.fixture
def herramientas():
    h = HerramientasNegocio(_Almacen(), _CRM())
    h._nombre_literal = staticmethod(lambda entradas, permitir: ("Ana Pérez", "me llamo Ana Pérez"))
    return h


def ofrecer(h, t, *partes):
    return h._ofrecer_inscripcion(t, list(partes) or ["inscribir"])


def ids(contenido):
    return [o.id for o in (contenido.buttons or contenido.rows)]


def dia_de_semana(publicacion, indice):
    fecha = fecha_en_lima(ahora() + timedelta(days=10 + indice))
    return SEMANA[fecha.weekday()]


def test_un_dia_mantiene_el_boton_de_hoy(herramientas):
    pub, _, dias = evento(1)
    p = ofrecer(herramientas, turno(pub, "quiero ir el jueves"))
    assert isinstance(p, PropuestaInteractiva)
    assert ids(p.contenido) == [f"inscribir:{pub['id']}"]
    assert p.contenido.buttons[0].title == "Acepto e inscribo"


def test_dos_dias_mantienen_todos_mas_cada_dia(herramientas):
    pub, _, dias = evento(2)
    p = ofrecer(herramientas, turno(pub, "quiero ir el jueves"))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}", *(f"inscribir:{pub['id']}:{d}" for d in dias)]
    assert p.contenido.buttons[0].title == "Acepto: todos"


def test_siete_dias_sin_dia_nombrado_dan_lista_con_todos_los_dias(herramientas):
    pub, _, dias = evento(7)
    p = ofrecer(herramientas, turno(pub, "quiero inscribirme"))
    c = p.contenido
    assert c.rows and not c.buttons and c.button_text == "Elegir día"
    assert ids(c) == [*(f"inscribir:{pub['id']}:{d}" for d in dias), f"inscribir:{pub['id']}"]
    assert c.rows[-1].title == "Todos los días"
    assert CONSENTIMIENTO in c.body
    assert len(c.body) <= 1024


def test_los_titulos_de_la_lista_llevan_el_dia_de_la_semana(herramientas):
    pub, _, _ = evento(7)
    c = ofrecer(herramientas, turno(pub)).contenido
    primero = fecha_en_lima(ahora() + timedelta(days=10))
    assert c.rows[0].title.endswith(f"{primero:%d/%m}")
    assert len(c.rows[0].title.split()[0]) == 3


def test_siete_dias_con_dia_nombrado_proponen_ese_dia_y_otro_dia(herramientas):
    pub, _, dias = evento(7)
    nombre = dia_de_semana(pub, 3)
    p = ofrecer(herramientas, turno(pub, f"quiero ir el {nombre}"))
    c = p.contenido
    assert ids(c) == [f"inscribir:{pub['id']}:{dias[3]}", f"evento:{pub['id']}:lista"]
    assert c.buttons[0].title.startswith("Acepto: ")
    assert [b.title for b in c.buttons][1] == "Otro día"
    assert CONSENTIMIENTO in c.body


def test_dos_dias_nombrados_dan_lista(herramientas):
    pub, _, _ = evento(7)
    texto = f"el {dia_de_semana(pub, 1)} y el {dia_de_semana(pub, 2)}"
    assert ofrecer(herramientas, turno(pub, texto)).contenido.rows


def test_dia_que_no_es_del_evento_da_lista(herramientas):
    pub, _, _ = evento(7)
    assert ofrecer(herramientas, turno(pub, "el 31 de diciembre")).contenido.rows


def test_otro_dia_muestra_la_lista_aunque_el_texto_nombre_un_dia(herramientas):
    pub, _, dias = evento(7)
    nombre = dia_de_semana(pub, 3)
    c = ofrecer(herramientas, turno(pub, f"el {nombre}"), "evento", str(pub["id"]), "lista").contenido
    assert c.rows and len(c.rows) == 8


def test_boton_de_evento_con_tercera_parte_desconocida_se_rechaza(herramientas):
    pub, _, _ = evento(7)
    with pytest.raises(ValueError, match="Botón inválido"):
        ofrecer(herramientas, turno(pub), "evento", str(pub["id"]), "otra")


def test_mas_de_nueve_dias_recortan_la_lista_a_diez_filas(herramientas):
    pub, _, dias = evento(12)
    c = ofrecer(herramientas, turno(pub)).contenido
    assert len(c.rows) == 10
    assert ids(c)[-1] == f"inscribir:{pub['id']}"
    assert f"inscribir:{pub['id']}:{dias[9]}" not in ids(c)


def test_campana_restringida_a_dos_dias_ofrece_solo_esos(herramientas):
    pub, _, dias = evento(7)
    pub["contenido"]["facts"]["dias"] = pub["contenido"]["facts"]["dias"][:2]
    p = ofrecer(herramientas, turno(pub, "quiero ir"))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}", *(f"inscribir:{pub['id']}:{d}" for d in dias[:2])]


def test_campana_restringida_a_cuatro_dias_lista_solo_esos(herramientas):
    pub, _, dias = evento(7)
    pub["contenido"]["facts"]["dias"] = pub["contenido"]["facts"]["dias"][2:6]
    c = ofrecer(herramientas, turno(pub)).contenido
    assert ids(c) == [*(f"inscribir:{pub['id']}:{d}" for d in dias[2:6]), f"inscribir:{pub['id']}"]


def test_dia_ya_cerrado_no_se_ofrece(herramientas):
    pub, _, dias = evento(7, inicio=0, cierre_min=60 * 24 * 2)  # los dos primeros ya cerraron
    c = ofrecer(herramientas, turno(pub)).contenido
    assert f"inscribir:{pub['id']}:{dias[0]}" not in ids(c)
    assert f"inscribir:{pub['id']}:{dias[6]}" in ids(c)


def test_consentimiento_que_no_cabe_deriva(herramientas):
    pub, _, _ = evento(7, consentimiento="x" * 1000)
    p = ofrecer(herramientas, turno(pub))
    assert not isinstance(p, PropuestaInteractiva) and p.derivar
    assert p.motivo == "consentimiento_extenso"
