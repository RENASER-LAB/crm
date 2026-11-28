"""B-07 (spec 042, FR-10, 13, 14, 16, 17): las alertas del pase, con reloj controlado y canal falso."""

from datetime import timedelta
from uuid import uuid4

import pytest
from conftest import entrada
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.atencion import Atencion
from renaser_conversacion.dominio.contratos import ComandoAtencion
from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.alertas import Alertas
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador

ANA, BETO, KELIN = "51999000001", "51999000002", "51999000003"
LEAD = "51999999001"


def publicar_marca(almacen, cuenta, escalamiento=None):
    escalamiento = {
        "activo": True,
        "minutos": {"siguiente": 5, "jefe": 15},
        "responsables": [
            {"nombre": "Ana", "telefono": ANA, "rol": "RESPONSABLE"},
            {"nombre": "Beto", "telefono": BETO, "rol": "RESPONSABLE"},
            {"nombre": "Kelin", "telefono": KELIN, "rol": "JEFE"},
        ],
    } | (escalamiento or {})
    contenido = {
        "type": "MARCA",
        "palabras": [],
        "respuesta": "Marca",
        "facts": {
            "marca_id": str(uuid4()),
            "nombre": "Marca de prueba",
            "cuentas": [str(cuenta["id"])],
            "escalamiento": escalamiento,
        },
    }
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
            published_at,approved_by)
            VALUES(%s,%s,'fixture',%s,1,%s,now()-interval '1 minute','admin-demo')""",
            (nuevo_id(), cuenta["ambito"], f"marca:{uuid4()}", Jsonb(contenido)),
        )


def aprobar_plantillas(almacen, cuenta):
    with almacen.conexion() as conn:
        for nombre in ("alerta_pase_humano", "alerta_pase_sin_atender"):
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',%s,'meta',%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    nombre,
                    ["1", "2", "3", "4"],
                    ahora() + timedelta(days=400),
                ),
            )


@pytest.fixture
def mundo(almacen, cuenta):
    almacen.settings.alertas_modo = "real"
    publicar_marca(almacen, cuenta)
    aprobar_plantillas(almacen, cuenta)
    almacen.ingresar([entrada(remitente=LEAD, texto="Quiero hablar con alguien, mi celular es 999888777")])
    cola = Cola(almacen)
    turno = cola.tomar()
    cola.completar(
        turno, Propuesta(respuesta="Te paso con alguien.", derivar=True, motivo="menu_pide_persona"), "fake"
    )
    return pase(almacen)


def pase(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM pase_humano ORDER BY abierto_en DESC LIMIT 1").fetchone()


def alertas_de(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM alerta_pase ORDER BY nivel").fetchall()


def resumen(almacen):
    return [(a["nivel"], a["responsable_nombre"], a["estado"], a["motivo"]) for a in alertas_de(almacen)]


def reloj(base, minutos):
    return lambda: base + timedelta(minutes=minutos, seconds=1)


def correr(almacen, base, minutos):
    return Alertas(almacen, reloj(base, minutos)).una_vez()


def destinos(almacen):
    with almacen.conexion() as conn:
        return [
            (e["contenido"]["name"], e["interlocutor"], e["contenido"]["variables"])
            for e in conn.execute(
                """SELECT e.contenido,i.interlocutor FROM envio e
                JOIN conversacion c ON c.id=e.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE e.origen='EQUIPO' ORDER BY e.created_at"""
            ).fetchall()
        ]


def test_las_tres_alertas_salen_a_los_5_y_15_minutos_a_quien_corresponde_una_sola_vez(almacen, cuenta, mundo):
    base = mundo["abierto_en"]
    correr(almacen, base, 0)
    assert [d[:2] for d in destinos(almacen)] == [("alerta_pase_humano", ANA)]
    correr(almacen, base, 4)
    assert len(destinos(almacen)) == 1
    correr(almacen, base, 5)
    correr(almacen, base, 15)
    correr(almacen, base, 16)
    assert [d[:2] for d in destinos(almacen)] == [
        ("alerta_pase_humano", ANA),
        ("alerta_pase_sin_atender", BETO),
        ("alerta_pase_sin_atender", KELIN),
    ]
    assert [(n, e) for n, _, e, _ in resumen(almacen)] == [(1, "ENVIADA"), (2, "ENVIADA"), (3, "ENVIADA")]


def test_dos_workers_a_la_vez_no_duplican_ninguna_alerta(almacen, cuenta, mundo):
    from concurrent.futures import ThreadPoolExecutor

    base = mundo["abierto_en"]
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(lambda _: correr(almacen, base, 20), range(4)))
    assert len(destinos(almacen)) == 3 and len(alertas_de(almacen)) == 3


def test_la_alerta_lleva_nombre_marca_y_motivo_pero_no_el_telefono_ni_el_resumen(almacen, cuenta, mundo):
    correr(almacen, mundo["abierto_en"], 0)
    [(_, _, variables)] = destinos(almacen)
    assert variables["1"] == "Ana" and variables["2"] == "Marca de prueba"
    assert variables["4"] == "pedir hablar con una persona"
    assert LEAD not in str(variables) and "999888777" not in str(variables)


def test_tomar_a_los_3_minutos_cancela_la_2_y_la_3(almacen, cuenta, mundo):
    base = mundo["abierto_en"]
    correr(almacen, base, 0)
    operador = Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa-alertas", "solo-prueba-12345678", ["chat:read", "chat:assign"], [cuenta["id"]]
    )
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion WHERE NOT equipo").fetchone()
    Atencion(almacen).comando(
        operador, c["id"], ComandoAtencion(action="TOMAR", expected_revision=c["revision"]), str(nuevo_id())
    )
    correr(almacen, base, 3)
    correr(almacen, base, 20)
    assert [(n, e, m) for n, _, e, m in resumen(almacen)][1:] == [
        (2, "OMITIDA", "atendido"),
        (3, "OMITIDA", "atendido"),
    ]
    assert len(destinos(almacen)) == 1


def test_un_responsable_con_baja_se_omite_y_la_cadena_sigue(almacen, cuenta, mundo):
    with almacen.conexion() as conn:
        conn.execute(
            "INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia) VALUES(%s,%s,%s,'BAJA','test')",
            (nuevo_id(), cuenta["ambito"], BETO),
        )
    correr(almacen, mundo["abierto_en"], 20)
    assert [(n, e, m) for n, _, e, m in resumen(almacen)] == [
        (1, "ENVIADA", None),
        (2, "OMITIDA", "baja"),
        (3, "ENVIADA", None),
    ]


def test_sin_plantilla_aprobada_se_omite_y_nunca_sale_texto_libre(almacen, cuenta, mundo):
    with almacen.conexion() as conn:
        conn.execute("DELETE FROM plantilla_autorizada")
    correr(almacen, mundo["abierto_en"], 0)
    assert resumen(almacen)[0][2:] == ("OMITIDA", "plantilla_no_aprobada")
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio WHERE origen='EQUIPO'").fetchone()["n"] == 0


def test_apagado_no_hace_nada_y_falso_registra_sin_enviar(almacen, cuenta, mundo):
    base = mundo["abierto_en"]
    almacen.settings.alertas_modo = "apagado"
    assert correr(almacen, base, 20) is False and alertas_de(almacen) == []
    almacen.settings.alertas_modo = "falso"
    correr(almacen, base, 20)
    assert [(n, e, m) for n, _, e, m in resumen(almacen)] == [
        (n, "ENVIADA", "canal_falso") for n in (1, 2, 3)
    ]
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM envio WHERE origen='EQUIPO'").fetchone()["n"] == 0


def test_al_apagar_el_modo_se_cancelan_las_pendientes_y_el_pase_puede_volver_al_bot(almacen, cuenta, mundo):
    base = mundo["abierto_en"]
    correr(almacen, base, 0)  # sale la 1; la 2 y la 3 quedan PROGRAMADAS
    assert [a["estado"] for a in alertas_de(almacen)][1:] == ["PROGRAMADA", "PROGRAMADA"]
    almacen.settings.alertas_modo = "apagado"
    assert correr(almacen, base, 1) is True
    assert [(a["estado"], a["motivo"]) for a in alertas_de(almacen)][1:] == [("OMITIDA", "apagado")] * 2
    assert correr(almacen, base, 20) is False  # ya no queda nada por hacer


def test_la_marca_con_las_alertas_apagadas_no_envia(almacen, cuenta):
    almacen.settings.alertas_modo = "real"
    publicar_marca(almacen, cuenta, {"activo": False})
    aprobar_plantillas(almacen, cuenta)
    almacen.ingresar([entrada()])
    cola = Cola(almacen)
    cola.completar(cola.tomar(), Propuesta(respuesta="Va", derivar=True, motivo="menu_pide_persona"), "fake")
    correr(almacen, pase(almacen)["abierto_en"], 20)
    assert alertas_de(almacen) == []


def test_la_alerta_no_pasa_por_el_horario_de_contacto(almacen, cuenta, mundo):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_comercial_dia,
            tope_comercial_semana,tope_transaccional_dia) VALUES(%s,'03:00','03:01',1,1,1)""",
            (cuenta["id"],),
        )
    correr(almacen, mundo["abierto_en"], 20)
    assert len(destinos(almacen)) == 3


def test_el_envio_de_la_alerta_sale_por_el_despachador_y_un_rechazo_la_deja_fallida(almacen, cuenta, mundo):
    base = mundo["abierto_en"]
    correr(almacen, base, 0)
    while Despachador(almacen, MetaFake()).una_vez():
        pass
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT estado FROM envio WHERE origen='EQUIPO'").fetchone()["estado"] == "ACEPTADO"
        )
        conn.execute(
            "UPDATE envio SET estado='RECHAZADO',motivo='canal',revision=revision+1 WHERE origen='EQUIPO'"
        )
    correr(almacen, base, 1)
    assert resumen(almacen)[0][2] == "FALLIDA"


def test_un_pase_con_alertas_pendientes_no_vuelve_al_bot(almacen, cuenta, mundo):
    correr(almacen, mundo["abierto_en"], 0)
    almacen.ingresar([entrada("m2", remitente=LEAD, texto="¿Hay alguien?")])
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET estado='ACEPTADO',revision=revision+1")
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE mensaje SET created_at=now()-interval '2 hours' WHERE direccion='SALIENTE'")
    assert Cola(almacen).devolver_sin_atender(30) == 0
    with almacen.conexion() as conn:
        conn.execute("UPDATE alerta_pase SET estado='ENVIADA' WHERE estado='PROGRAMADA'")
    assert Cola(almacen).devolver_sin_atender(30) == 1
