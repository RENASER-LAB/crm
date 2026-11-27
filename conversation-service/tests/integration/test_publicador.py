"""G2 (spec 044, B-06): el worker del publicador, con CRM falso, reloj controlado y canal falso."""

# ruff: noqa: F811  (las fixtures de otros módulos de prueba se importan y se reciben por nombre)

import asyncio
from concurrent.futures import ThreadPoolExecutor
from datetime import timedelta

import pytest
from conftest import entrada
from test_alertas import ANA, KELIN, publicar_marca

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.infraestructura.crm_grupos import Persona, PublicacionVencida
from renaser_conversacion.workers.publicador import Publicador

ROSA, LUIS = "51999111001", "51999111002"
PLANTILLAS = {
    "grupo_publicar_aviso": ["1", "2"],
    "grupo_publicar_recordatorio": ["1", "2"],
    "grupo_publicar_sin_marcar": ["1", "2", "3", "4"],
}


class CrmGruposFalso:
    """El CRM de mentira: devuelve lo vencido y apunta los estados que el bot le informa."""

    def __init__(self, items):
        self.items, self.llamadas, self.estados, self.caido = items, [], [], False

    async def vencidas(self, hasta):
        self.llamadas.append("vencidas")
        return list(self.items)

    async def informar_estado(self, publicacion_id, estado, ocurrio_en, clave):
        self.llamadas.append("estado")
        if self.caido:
            raise ErrorDominio("crm_temporal", "CRM caído", 503, True)
        self.estados.append((str(publicacion_id), estado, clave))


def publicacion(vence, **kw):
    datos = {
        "id": str(nuevo_id()),
        "grupo": "Lima Norte",
        "programada_para": vence,
        "estado": "PROGRAMADA",
        "tipo": "TEXTO",
        "texto": "Hoy a las 7 p. m. clase en vivo. Te esperamos.",
        "enlace_archivo": None,
        "administradora": Persona("Rosa", ROSA),
        "segundo_administrador": Persona("Luis", LUIS),
        "minutos_recordatorio": 30,
        "minutos_jefe": 60,
        "cuenta_id": None,
    }
    return PublicacionVencida(**(datos | kw))


@pytest.fixture
def mundo(almacen, cuenta):
    almacen.settings.publicador_modo = "real"
    publicar_marca(almacen, cuenta)
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin) VALUES(%s,'00:00','23:59:59')",
            (cuenta["id"],),
        )
        for nombre, variables in PLANTILLAS.items():
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'meta',%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    nombre,
                    variables,
                    ahora() + timedelta(days=400),
                ),
            )
    return ahora() - timedelta(minutes=1)


def correr(almacen, crm, vence, minutos):
    reloj = lambda: vence + timedelta(minutes=minutos, seconds=1)  # noqa: E731
    return asyncio.run(Publicador(almacen, crm, reloj).una_vez())


def salidas(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT i.interlocutor, e.contenido, e.proposito, e.proposito_ref FROM envio e
            JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE e.origen='EQUIPO' ORDER BY e.created_at, e.id"""
        ).fetchall()


def avisos(almacen):
    with almacen.conexion() as conn:
        return [
            (a["nivel"], a["estado"], a["motivo"])
            for a in conn.execute("SELECT * FROM aviso_publicacion_grupo ORDER BY nivel").fetchall()
        ]


def abrir_ventana(almacen, telefono):
    almacen.ingresar([entrada(f"w-{telefono}", "hola", remitente=telefono)])


def test_apagado_no_llama_al_crm_ni_escribe(almacen, cuenta, mundo):
    almacen.settings.publicador_modo = "apagado"
    crm = CrmGruposFalso([publicacion(mundo)])
    assert correr(almacen, crm, mundo, 0) is False
    assert crm.llamadas == [] and salidas(almacen) == [] and avisos(almacen) == []


def test_con_la_ventana_abierta_sale_el_mensaje_listo_y_el_boton_publicado(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    pub = publicacion(mundo)
    correr(almacen, CrmGruposFalso([pub]), mundo, 0)
    mensaje, boton = salidas(almacen)
    assert mensaje["interlocutor"] == ROSA
    assert mensaje["contenido"] == {"type": "text", "body": pub.texto}
    assert boton["contenido"]["type"] == "interactive"
    assert boton["contenido"]["buttons"] == [{"id": f"gpub:ok:{pub.id}", "title": "Publicado"}]
    assert {s["proposito"] for s in salidas(almacen)} == {"PUBLICACION_GRUPO"}
    assert {s["proposito_ref"] for s in salidas(almacen)} == {pub.id}


def test_una_imagen_sale_por_el_enlace_firmado_con_el_texto_de_pie(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    pub = publicacion(mundo, tipo="IMAGEN", enlace_archivo="https://crm.ejemplo/a/firmado")
    correr(almacen, CrmGruposFalso([pub]), mundo, 0)
    medio = salidas(almacen)[0]["contenido"]
    assert (medio["type"], medio["kind"], medio["link"]) == ("media", "image", pub.enlace_archivo)
    assert medio["caption"] == pub.texto


def test_un_audio_sale_sin_pie(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    pub = publicacion(mundo, tipo="AUDIO", enlace_archivo="https://crm.ejemplo/a/audio")
    correr(almacen, CrmGruposFalso([pub]), mundo, 0)
    medio = salidas(almacen)[0]["contenido"]
    assert (medio["kind"], medio.get("caption")) == ("audio", None)


def test_con_la_ventana_cerrada_sale_la_plantilla_con_el_boton_ver_mensaje(almacen, cuenta, mundo):
    pub = publicacion(mundo)
    correr(almacen, CrmGruposFalso([pub]), mundo, 0)
    [plantilla] = salidas(almacen)
    assert plantilla["contenido"]["name"] == "grupo_publicar_aviso"
    assert plantilla["contenido"]["variables"] == {"1": "Rosa", "2": "Lima Norte"}
    assert plantilla["contenido"]["quick_replies"] == [f"gpub:ver:{pub.id}"]


def test_una_publicacion_vencida_se_entrega_una_sola_vez_aunque_corran_dos_workers(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    crm = CrmGruposFalso([publicacion(mundo)])
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(lambda _: correr(almacen, crm, mundo, 0), range(4)))
    assert len(salidas(almacen)) == 2  # el mensaje y el botón, una vez
    assert [a[:2] for a in avisos(almacen) if a[1] != "PROGRAMADA"] == [(1, "ENVIADA")]


def test_los_niveles_salen_a_los_30_y_60_minutos_a_quien_corresponde(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    abrir_ventana(almacen, LUIS)
    abrir_ventana(almacen, KELIN)
    crm = CrmGruposFalso([publicacion(mundo)])
    for minutos in (0, 29, 30, 59, 60, 61):
        correr(almacen, crm, mundo, minutos)
    destinos = [s["interlocutor"] for s in salidas(almacen)]
    # nivel 1: mensaje + botón a Rosa; nivel 2: a Rosa y a Luis; nivel 3: solo a Kelin
    assert destinos == [ROSA, ROSA, ROSA, LUIS, KELIN]
    assert [a[:2] for a in avisos(almacen)] == [(1, "ENVIADA"), (2, "ENVIADA"), (3, "ENVIADA")]
    assert [e[1] for e in crm.estados] == ["ENTREGADA", "RECORDADA", "AVISADA_JEFE"]


def test_sin_jefe_el_nivel_3_se_omite_y_se_ve(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM publicacion")
    publicar_marca(
        almacen, cuenta, {"responsables": [{"nombre": "Ana", "telefono": ANA, "rol": "RESPONSABLE"}]}
    )
    correr(almacen, CrmGruposFalso([publicacion(mundo)]), mundo, 61)
    assert (3, "OMITIDA", "sin_jefe") in avisos(almacen)


def test_el_nivel_1_con_mas_de_3_horas_de_atraso_falla_por_atraso(almacen, cuenta, mundo):
    crm = CrmGruposFalso([publicacion(mundo)])
    correr(almacen, crm, mundo, 181)
    assert (1, "FALLIDA", "atraso") in avisos(almacen)
    # La entrega del nivel 1 ya no sirve: no sale ni el mensaje ni su aviso (el recordatorio y el jefe sí).
    assert all(s["contenido"].get("name") != "grupo_publicar_aviso" for s in salidas(almacen))
    assert not any(s["contenido"].get("type") == "text" for s in salidas(almacen))
    assert "FALLIDA" in [e[1] for e in crm.estados]


def test_el_estado_se_informa_al_crm_sin_perderse_si_el_crm_se_cae(almacen, cuenta, mundo):
    abrir_ventana(almacen, ROSA)
    pub = publicacion(mundo)
    crm = CrmGruposFalso([pub])
    crm.caido = True
    correr(almacen, crm, mundo, 0)
    assert crm.estados == []
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT * FROM estado_publicacion_envio").fetchone()
        assert (fila["estado"], fila["entrega"], fila["intentos"]) == ("ENTREGADA", "PENDIENTE", 1)
        conn.execute("UPDATE estado_publicacion_envio SET siguiente_en=now()-interval '1 hour'")
    crm.caido = False
    correr(almacen, crm, mundo, 0)
    assert [e[:2] for e in crm.estados] == [(pub.id, "ENTREGADA")]
    correr(almacen, crm, mundo, 0)
    assert len(crm.estados) == 1  # una vez entregado, no se repite
    assert len(salidas(almacen)) == 2  # y el mensaje a Rosa tampoco se duplicó


def test_en_modo_falso_se_registra_pero_no_se_envia_nada(almacen, cuenta, mundo):
    almacen.settings.publicador_modo = "falso"
    correr(almacen, CrmGruposFalso([publicacion(mundo)]), mundo, 0)
    assert salidas(almacen) == []
    assert avisos(almacen)[0] == (1, "ENVIADA", "canal_falso")


def test_lo_que_espera_en_la_cola_no_se_invalida_cuando_sale_otro_mensaje_a_la_misma_administradora(
    almacen, cuenta, mundo
):
    """El mensaje, su botón y la segunda publicación se encolan uno tras otro: ninguno debe quedar con la
    revisión de la conversación vieja, o el despachador lo rechaza (`revision_obsoleta`) y no sale."""
    abrir_ventana(almacen, ROSA)
    correr(almacen, CrmGruposFalso([publicacion(mundo), publicacion(mundo)]), mundo, 0)
    with almacen.conexion() as conn:
        revision = conn.execute(
            """SELECT c.revision FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s""",
            (ROSA,),
        ).fetchone()["revision"]
        viejas = conn.execute(
            """SELECT count(*) AS n FROM envio WHERE origen='EQUIPO' AND estado='PENDIENTE'
            AND expected_revision<>%s""",
            (revision,),
        ).fetchone()["n"]
    assert len(salidas(almacen)) == 4  # dos mensajes y dos botones
    assert viejas == 0
