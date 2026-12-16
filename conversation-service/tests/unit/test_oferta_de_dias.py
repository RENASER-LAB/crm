"""Oferta de inscripción por día (spec 020): botones, lista y «sumar un día». Sin base ni red."""

import asyncio
from contextlib import contextmanager
from datetime import timedelta
from types import SimpleNamespace
from uuid import uuid4

import pytest

from renaser_conversacion.dominio import operaciones
from renaser_conversacion.dominio.contratos import SujetoCanal
from renaser_conversacion.dominio.dia_nombrado import SEMANA, fecha_en_lima
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.dominio.operaciones import (
    HerramientasNegocio,
    PropuestaInteractiva,
    textos_del_tramo,
)

CONSENTIMIENTO = "Autorizo a RENASER a enviarme mi entrada y recordatorios por WhatsApp."


class _Resultado:
    def __init__(self, fila):
        self.fila = fila

    def fetchone(self):
        return self.fila


class _Almacen:
    settings = SimpleNamespace(lease_seconds=60)

    @contextmanager
    def conexion(self):
        # Sin enlace de campaña (atribucion_campana vacía); el resto de consultas devuelve una fila.
        yield SimpleNamespace(
            execute=lambda sql, *a, **k: _Resultado(None if "atribucion_campana" in sql else {"?column?": 1})
        )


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


def mensaje(texto, direccion="ENTRANTE", hace=0, contenido=None, tipo="text"):
    return {
        "id": uuid4(),
        "direccion": direccion,
        "tipo": tipo,
        "texto": texto,
        "contenido": contenido or {},
        "occurred_at": ahora() - timedelta(minutes=hace),
    }


def turno(publicacion, texto="", historial=()):
    """`historial` viene antes del mensaje de ahora, como en el bot (que también lo repite en `entradas`)."""
    entradas = [mensaje(texto)] if texto else []
    return {
        "id": uuid4(),
        "ambito": "ambito",
        "cuenta_id": "cuenta",
        "entradas": entradas,
        "publicaciones": [publicacion],
        "historial": [*historial, *entradas],
    }


@pytest.fixture
def herramientas():
    h = HerramientasNegocio(_Almacen(), _CRM())
    h._nombre_literal = staticmethod(lambda entradas, permitir: ("Ana Pérez", "me llamo Ana Pérez"))
    return h


def ofrecer(h, t, *partes):
    return h._ofrecer_inscripcion(t, list(partes) or ["inscribir"])


def ids(contenido):
    """Las opciones de aceptar (sin «Sin recibir mensajes», que tiene sus propias pruebas)."""
    return [o.id for o in (contenido.buttons or contenido.rows) if not o.id.startswith("inscribir-sin:")]


def ids_sin_mensajes(contenido):
    return [o.id for o in (contenido.buttons or contenido.rows) if o.id.startswith("inscribir-sin:")]


def dia_de_semana(publicacion, indice):
    fecha = fecha_en_lima(ahora() + timedelta(days=10 + indice))
    return SEMANA[fecha.weekday()]


def test_un_dia_mantiene_el_boton_de_hoy(herramientas):
    pub, _, dias = evento(1)
    p = ofrecer(herramientas, turno(pub, "quiero ir el jueves"))
    assert isinstance(p, PropuestaInteractiva)
    assert ids(p.contenido) == [f"inscribir:{pub['id']}"]
    assert p.contenido.buttons[0].title == "Acepto e inscribo"


def test_dos_dias_van_en_lista_para_que_quepa_sin_recibir_mensajes(herramientas):
    pub, _, dias = evento(2)
    p = ofrecer(herramientas, turno(pub))
    assert ids(p.contenido) == [*(f"inscribir:{pub['id']}:{d}" for d in dias), f"inscribir:{pub['id']}"]
    assert p.contenido.rows[-2].title == "Todos los días"
    assert ids_sin_mensajes(p.contenido) == [f"inscribir-sin:{pub['id']}"]


def test_un_dia_ofrece_aceptar_o_inscribirse_sin_mensajes(herramientas):
    pub, _, _ = evento(1)
    p = ofrecer(herramientas, turno(pub))
    assert [b.title for b in p.contenido.buttons] == ["Acepto e inscribo", "Sin recibir mensajes"]
    assert ids_sin_mensajes(p.contenido) == [f"inscribir-sin:{pub['id']}"]


def test_con_dia_nombrado_la_opcion_sin_mensajes_es_de_ese_dia(herramientas):
    pub, _, dias = evento(7)
    p = ofrecer(herramientas, turno(pub, f"quiero ir el {dia_de_semana(pub, 3)}"))
    assert [b.title for b in p.contenido.buttons][-1] == "Sin recibir mensajes"
    assert ids_sin_mensajes(p.contenido) == [f"inscribir-sin:{pub['id']}:{dias[3]}"]


def test_la_lista_trae_sin_recibir_mensajes_para_todos_los_dias(herramientas):
    pub, _, _ = evento(7)
    c = ofrecer(herramientas, turno(pub)).contenido
    assert c.rows[-1].title == "Sin recibir mensajes" and len(c.rows) == 9
    assert ids_sin_mensajes(c) == [f"inscribir-sin:{pub['id']}"]
    assert "Sin recibir mensajes" in c.body


def test_la_oferta_con_sin_mensajes_sigue_cabiendo_en_el_cuerpo(herramientas):
    pub, _, _ = evento(7)
    assert len(ofrecer(herramientas, turno(pub)).contenido.body) <= 1024


def test_siete_dias_sin_dia_nombrado_dan_lista_con_todos_los_dias(herramientas):
    pub, _, dias = evento(7)
    p = ofrecer(herramientas, turno(pub, "quiero inscribirme"))
    c = p.contenido
    assert c.rows and not c.buttons and c.button_text == "Elegir día"
    assert ids(c) == [*(f"inscribir:{pub['id']}:{d}" for d in dias), f"inscribir:{pub['id']}"]
    assert c.rows[-2].title == "Todos los días"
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


MESES = (
    "enero",
    "febrero",
    "marzo",
    "abril",
    "mayo",
    "junio",
    "julio",
    "agosto",
    "setiembre",
    "octubre",
    "noviembre",
    "diciembre",
)


def test_dia_que_no_es_del_evento_da_lista(herramientas):
    pub, _, _ = evento(7)
    # Relativa a hoy, como el evento: una fecha fija («31 de diciembre») cae dentro de él algunos días.
    fuera = fecha_en_lima(ahora() + timedelta(days=40))
    assert ofrecer(herramientas, turno(pub, f"el {fuera.day} de {MESES[fuera.month - 1]}")).contenido.rows


def test_otro_dia_muestra_la_lista_aunque_el_texto_nombre_un_dia(herramientas):
    pub, _, dias = evento(7)
    nombre = dia_de_semana(pub, 3)
    c = ofrecer(herramientas, turno(pub, f"el {nombre}"), "evento", str(pub["id"]), "lista").contenido
    assert c.rows and len(c.rows) == 9


def test_boton_de_evento_con_tercera_parte_desconocida_se_rechaza(herramientas):
    pub, _, _ = evento(7)
    with pytest.raises(ValueError, match="Botón inválido"):
        ofrecer(herramientas, turno(pub), "evento", str(pub["id"]), "otra")


def test_mas_de_ocho_dias_recortan_la_lista_a_diez_filas(herramientas):
    pub, _, dias = evento(12)
    c = ofrecer(herramientas, turno(pub)).contenido
    assert len(c.rows) == 10
    assert ids(c)[-1] == f"inscribir:{pub['id']}"
    assert f"inscribir:{pub['id']}:{dias[8]}" not in ids(c)
    assert ids_sin_mensajes(c) == [f"inscribir-sin:{pub['id']}"]


def con_campana(monkeypatch, dias):
    """La persona llegó por el enlace (c:…) de una campaña limitada a `dias`."""
    propios = {str(d) for d in dias}
    monkeypatch.setattr(operaciones, "_dias_de_su_campana", lambda *a: propios)


def test_campana_de_un_dia_ofrece_solo_ese_dia(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[3:4])
    p = ofrecer(herramientas, turno(pub, "quiero ir"))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}"]
    assert p.contenido.buttons[0].title == "Acepto e inscribo"


def test_campana_de_dos_dias_ofrece_solo_esos(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[:2])
    p = ofrecer(herramientas, turno(pub, "quiero ir"))
    assert ids(p.contenido) == [*(f"inscribir:{pub['id']}:{d}" for d in dias[:2]), f"inscribir:{pub['id']}"]


def test_campana_de_cuatro_dias_lista_solo_esos(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[2:6])
    c = ofrecer(herramientas, turno(pub)).contenido
    assert ids(c) == [*(f"inscribir:{pub['id']}:{d}" for d in dias[2:6]), f"inscribir:{pub['id']}"]


def test_campana_con_dias_ya_cerrados_no_ofrece_nada(herramientas, monkeypatch):
    pub, _, _ = evento(7)
    con_campana(monkeypatch, [uuid4()])
    p = ofrecer(herramientas, turno(pub))
    assert not isinstance(p, PropuestaInteractiva) and p.motivo == "menu_sin_inscripcion"


def test_todos_los_dias_de_un_boton_respeta_la_campana():
    pub, _, dias = evento(7)
    facts = pub["contenido"]["facts"]
    assert len(operaciones._dias_del_boton("inscribir:x", facts)) == 7
    assert operaciones._dias_del_boton("inscribir:x", facts, {str(dias[1])}) == [str(dias[1])]


def test_dias_de_su_campana_lee_la_atribucion_y_la_campana_publicada(monkeypatch):
    evento_id = uuid4()
    dias = [uuid4(), uuid4()]
    campana = {"type": "CAMPANA", "facts": {"evento_id": str(evento_id), "codigo": "AbC123", "dias": dias}}
    otra = {"type": "CAMPANA", "facts": {"evento_id": str(evento_id), "codigo": "otra", "dias": [uuid4()]}}
    monkeypatch.setattr(
        operaciones.conocimiento,
        "publicaciones",
        lambda conn, ambito: [{"contenido": c} for c in (otra, campana)],
    )
    conn = SimpleNamespace(execute=lambda *a: _Resultado({"codigo": "abc123"}))
    assert operaciones._dias_de_su_campana(conn, "a", uuid4(), evento_id) == {str(d) for d in dias}
    assert operaciones._dias_de_su_campana(conn, "a", uuid4(), uuid4()) is None
    sin_enlace = SimpleNamespace(execute=lambda *a: _Resultado(None))
    assert operaciones._dias_de_su_campana(sin_enlace, "a", uuid4(), evento_id) is None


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


# --- «También el viernes» (sumar un día) -------------------------------------------------------


def sujeto(turno, mensaje):
    return SujetoCanal(
        account_id=nuevo_id(),
        interlocutor="51999999999",
        conversation_id=nuevo_id(),
        message_id=nuevo_id(),
        provider_message_id="wamid.1",
        occurred_at=ahora(),
        evidence_hash="a" * 64,
    )


def registro(evento_id, dias, estado="CONFIRMADO"):
    return SimpleNamespace(registro_id=uuid4(), evento_id=evento_id, estado=estado, dias=list(dias))


def sumar(publicacion, registros, texto):
    h = HerramientasNegocio(_Almacen(), _CRM(registros))
    h._sujeto = sujeto
    return asyncio.run(h._ofrecer_sumar_dia(turno(publicacion, texto), None))


def test_tambien_otro_dia_ofrece_sumar_solo_ese_dia():
    pub, evento_id, dias = evento(7)
    r = registro(evento_id, [dias[1]])
    p = sumar(pub, [r], f"también el {dia_de_semana(pub, 2)}")
    assert p.motivo == "oferta_sumar_dia"
    assert ids(p.contenido) == [f"sumar:{r.registro_id}:{dias[2]}"]
    assert p.contenido.buttons[0].title.startswith("Sumar ")


def test_sumar_un_dia_que_ya_tiene_no_ofrece_nada():
    pub, evento_id, dias = evento(7)
    assert sumar(pub, [registro(evento_id, [dias[2]])], f"también el {dia_de_semana(pub, 2)}") is None


def test_sin_palabra_de_sumar_no_ofrece_nada():
    pub, evento_id, dias = evento(7)
    assert sumar(pub, [registro(evento_id, [dias[1]])], f"el {dia_de_semana(pub, 2)}") is None


def test_sin_dia_claro_o_sin_registro_vigente_no_ofrece_nada():
    pub, evento_id, dias = evento(7)
    assert sumar(pub, [registro(evento_id, [dias[1]])], "también quiero ir") is None
    assert sumar(pub, [], f"también el {dia_de_semana(pub, 2)}") is None
    cancelado = registro(evento_id, [dias[1]], estado="CANCELADO")
    assert sumar(pub, [cancelado], f"también el {dia_de_semana(pub, 2)}") is None


def test_un_boton_sumar_exige_que_el_dia_siga_abierto():
    from renaser_conversacion.dominio.operaciones import _dias_abiertos_del_evento

    pub, evento_id, dias = evento(3)
    abiertos = _dias_abiertos_del_evento(turno(pub), evento_id)
    assert set(abiertos) == {str(d) for d in dias}
    assert _dias_abiertos_del_evento(turno(pub), uuid4()) == {}


def test_error_de_dominio_del_crm_no_rompe_la_conversacion():
    pub, evento_id, dias = evento(7)
    h = HerramientasNegocio(_Almacen(), _CRM())
    h._sujeto = sujeto

    async def falla(peticion):
        raise ErrorDominio("crm_temporal", "caído", 503)

    h.crm.resolver_identidad = falla
    assert asyncio.run(h._ofrecer_sumar_dia(turno(pub, f"también el {dia_de_semana(pub, 2)}"), None)) is None


def test_cambiar_de_dia_ofrece_dejar_solo_el_nuevo():
    pub, evento_id, dias = evento(7)
    r = registro(evento_id, [dias[1]])
    p = sumar(pub, [r], f"mejor el {dia_de_semana(pub, 2)}")
    assert p.motivo == "oferta_sumar_dia"
    assert ids(p.contenido) == [f"cambiar:{r.registro_id}:{dias[2]}"]
    assert p.contenido.buttons[0].title.startswith("Cambiar a ")


def test_cambiar_al_mismo_dia_que_ya_tiene_no_ofrece_nada():
    pub, evento_id, dias = evento(7)
    assert sumar(pub, [registro(evento_id, [dias[2]])], f"solo el {dia_de_semana(pub, 2)}") is None


def test_solo_un_dia_estando_en_dos_ofrece_quedarse_con_ese():
    pub, evento_id, dias = evento(7)
    r = registro(evento_id, [dias[1], dias[2]])
    p = sumar(pub, [r], f"solo el {dia_de_semana(pub, 2)}")
    assert ids(p.contenido) == [f"cambiar:{r.registro_id}:{dias[2]}"]


# --- El día dicho antes de dar el nombre -------------------------------------------------------


def oferta_previa(pid, hace=0):
    return mensaje(
        "Inscripción", "SALIENTE", hace, {"type": "interactive", "buttons": [{"id": f"inscribir:{pid}"}]}
    )


def test_el_dia_dicho_antes_de_dar_el_nombre_se_propone(herramientas):
    pub, _, dias = evento(7)
    antes = [
        mensaje(f"quiero ir el {dia_de_semana(pub, 3)}", hace=2),
        mensaje("¿Cómo te llamas?", "SALIENTE", 2),
    ]
    p = ofrecer(herramientas, turno(pub, "Ana Torres", antes))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}:{dias[3]}", f"evento:{pub['id']}:lista"]


def test_entre_dos_dias_dichos_vale_el_mas_reciente(herramientas):
    pub, _, dias = evento(7)
    antes = [
        mensaje(f"el {dia_de_semana(pub, 1)}", hace=5),
        mensaje(f"mejor el {dia_de_semana(pub, 4)}", hace=3),
    ]
    p = ofrecer(herramientas, turno(pub, "Ana Torres", antes))
    assert ids(p.contenido)[0] == f"inscribir:{pub['id']}:{dias[4]}"


def test_un_mensaje_reciente_ambiguo_da_lista(herramientas):
    pub, _, _ = evento(7)
    antes = [
        mensaje(f"el {dia_de_semana(pub, 1)}", hace=5),
        mensaje(f"{dia_de_semana(pub, 2)} o {dia_de_semana(pub, 3)}", hace=3),
    ]
    assert ofrecer(herramientas, turno(pub, "Ana Torres", antes)).contenido.rows


def test_el_dia_de_antes_de_la_ultima_oferta_ya_no_cuenta(herramientas):
    pub, _, _ = evento(7)
    antes = [mensaje(f"el {dia_de_semana(pub, 3)}", hace=10), oferta_previa(pub["id"], 9)]
    assert ofrecer(herramientas, turno(pub, "Ana Torres", antes)).contenido.rows


def test_el_dia_de_antes_del_ultimo_resultado_ya_no_cuenta(herramientas):
    pub, _, _ = evento(7)
    resultado = mensaje("Tu inscripción quedó registrada. Pulsa un botón.", "SALIENTE", 9)
    antes = [mensaje(f"el {dia_de_semana(pub, 3)}", hace=10), resultado]
    assert textos_del_tramo(antes, [], ahora()) == []


def test_el_dia_de_hace_mas_de_24_horas_no_cuenta(herramientas):
    pub, _, _ = evento(7)
    antes = [mensaje(f"el {dia_de_semana(pub, 3)}", hace=25 * 60)]
    assert ofrecer(herramientas, turno(pub, "Ana Torres", antes)).contenido.rows


def test_el_tramo_toma_solo_texto_de_la_persona_sin_repetir_lo_de_ahora():
    antes = [
        mensaje("hola", hace=3),
        mensaje("¿Cómo te llamas?", "SALIENTE", 3),
        mensaje("", hace=2, tipo="interactive"),
    ]
    ahora_ = mensaje("Ana Torres")
    assert textos_del_tramo([*antes, ahora_], [ahora_], ahora()) == ["hola", "Ana Torres"]


def test_con_varios_eventos_el_dia_nombrado_sobrevive_al_elegir_el_evento(herramientas):
    pub, _, dias = evento(7)
    otro, _, _ = evento(3)
    otro["contenido"]["facts"]["slug"] = "otro-26"
    t = turno(pub, "", [mensaje(f"quiero ir el {dia_de_semana(pub, 2)}", hace=3)])
    t["publicaciones"] = [pub, otro]
    p = ofrecer(herramientas, t, "evento", str(pub["id"]))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}:{dias[2]}", f"evento:{pub['id']}:lista"]


def test_sumar_acepta_un_dia_fuera_de_la_campana_porque_gana_la_persona(monkeypatch):
    pub, evento_id, dias = evento(7)
    con_campana(monkeypatch, dias[:2])
    r = registro(evento_id, [dias[0]])
    dentro = sumar(pub, [r], f"también el {dia_de_semana(pub, 1)}")
    fuera = sumar(pub, [r], f"también el {dia_de_semana(pub, 3)}")
    assert ids(dentro.contenido) == [f"sumar:{r.registro_id}:{dias[1]}"]
    assert ids(fuera.contenido) == [f"sumar:{r.registro_id}:{dias[3]}"]


def test_cambiar_a_un_dia_fuera_de_la_campana_ofrece_el_boton_sin_derivar(monkeypatch):
    pub, evento_id, dias = evento(7)
    con_campana(monkeypatch, dias[:1])
    r = registro(evento_id, [dias[0]])
    p = sumar(pub, [r], f"mejor solo el {dia_de_semana(pub, 5)}")
    assert ids(p.contenido) == [f"cambiar:{r.registro_id}:{dias[5]}"] and not p.derivar


def test_campana_de_un_dia_y_la_persona_nombra_otro_se_propone_el_que_nombra(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[4:5])
    p = ofrecer(herramientas, turno(pub, f"quiero ir el {dia_de_semana(pub, 5)}"))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}:{dias[5]}", f"evento:{pub['id']}:lista"]


def test_campana_de_un_dia_y_la_persona_nombra_el_mismo_sigue_como_siempre(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[4:5])
    p = ofrecer(herramientas, turno(pub, f"quiero ir el {dia_de_semana(pub, 4)}"))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}"]
    assert dias[4]


def test_otro_dia_con_campana_vuelve_a_los_dias_de_la_campana(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[:2])
    t = turno(pub, f"el {dia_de_semana(pub, 5)}")
    c = ofrecer(herramientas, t, "evento", str(pub["id"]), "lista").contenido
    assert ids(c) == [*(f"inscribir:{pub['id']}:{d}" for d in dias[:2]), f"inscribir:{pub['id']}"]


def test_campana_de_un_dia_y_la_persona_no_nombra_ninguno_la_oferta_sigue_limitada(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[4:5])
    p = ofrecer(herramientas, turno(pub, "quiero ir"))
    assert ids(p.contenido) == [f"inscribir:{pub['id']}"]


def test_el_evento_dicho_antes_del_nombre_tambien_se_recuerda(herramientas):
    pub, _, dias = evento(7)
    otro, _, _ = evento(7)
    otro["contenido"]["facts"]["slug"] = "otro-26"
    antes = [mensaje(f"quiero inscribirme en diario-26, el {dia_de_semana(pub, 2)}", hace=2)]
    t = turno(pub, "Ana Torres", antes)
    t["publicaciones"] = [pub, otro]
    esperado = [f"inscribir:{pub['id']}:{dias[2]}", f"evento:{pub['id']}:lista"]
    assert ids(ofrecer(herramientas, t).contenido) == esperado


def test_todos_los_dias_dice_cuantos_inscribe_de_verdad_con_un_enlace_de_campana(herramientas, monkeypatch):
    pub, _, dias = evento(7)
    con_campana(monkeypatch, dias[:3])
    # «Todos» inscribe los 3 días de la campaña, no los que muestre la lista.
    c = ofrecer(herramientas, turno(pub), "evento", str(pub["id"]), "lista").contenido
    todos = next(f for f in c.rows if f.title == "Todos los días")
    assert todos.description == "Los 3 días"


def test_todos_los_dias_sin_campana_cuenta_los_de_la_lista(herramientas):
    pub, _, _ = evento(5)
    c = ofrecer(herramientas, turno(pub)).contenido
    assert next(f for f in c.rows if f.title == "Todos los días").description == "Los 5 días"
