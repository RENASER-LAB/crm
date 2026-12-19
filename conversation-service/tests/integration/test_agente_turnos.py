"""B-11 (spec 041): el agente en el turno: solo donde está encendido y sin romper nada."""

import pytest
from conftest import entrada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.agente import Agente
from renaser_conversacion.dominio.agente_salida import SalidaAgente
from renaser_conversacion.infraestructura.agente_modelo import ModeloFalso
from renaser_conversacion.infraestructura.agente_registro import RegistroAgente
from renaser_conversacion.workers.turnos import Turnos

TEXTOS = {"sin_dato": "Eso lo confirma una persona.", "pase_humano": "Te paso con una persona."}


class Crm:
    cuentas = frozenset()

    async def perfil(self, turno):
        return {"negocio": "Tienda"}

    async def entrada(self, turno, evento):
        return None


class Puertos:
    def vip_ofrecido(self, turno, ref):
        return False


def preparar(almacen, cuenta, encendido=True, guion=None, instrucciones="Sé breve.", modo="falso"):
    almacen.settings = almacen.settings.model_copy(
        update={"agente_modo": modo, "lease_seconds": 60, "agente_timeout_s": 5}
    )
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET agente_ia=%s,proposito='VENTAS',revision=revision+1 WHERE id=%s",
            (encendido, cuenta["id"]),
        )
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    modelo = ModeloFalso(guion)
    turnos.agente = Agente(almacen.settings, modelo, RegistroAgente(almacen), Crm(), Puertos())
    # La marca del número llega por el feed; aquí se la damos al turno sin tocar el catálogo.
    original = turnos.cola.tomar

    def con_marca(modo="general"):
        turno = original(modo)
        if turno and instrucciones:
            turno["marca"] = {
                "nombre": "MarcaEj",
                "agente": {"version": 2, "instrucciones": instrucciones, "textos": TEXTOS},
            }
        return turno

    turnos.cola.tomar = con_marca
    return turnos, modelo


def escribir(almacen, texto, segundos=20, id_="m1"):
    """El mensaje llegó hace `segundos` (el agente espera su `agente_espera_s` antes de tomar el turno)."""
    almacen.ingresar([entrada(id_, texto)])
    with almacen.conexion() as conn:
        conn.execute("ALTER TABLE mensaje DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE mensaje SET created_at=now()-(%s * interval '1 second')", (segundos,))
        conn.execute("ALTER TABLE mensaje ENABLE TRIGGER revision_creciente")


def salidas(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT m.texto,e.derivacion,e.no_antes_de,i.modelo FROM envio e
            JOIN mensaje m ON m.id=e.mensaje_id JOIN conversacion c ON c.id=e.conversacion_id
            LEFT JOIN ejecucion_ia i ON i.conversacion_id=c.id ORDER BY m.secuencia"""
        ).fetchall()


async def test_con_el_agente_encendido_responde_con_burbujas_y_queda_medido(almacen, cuenta):
    turnos, modelo = preparar(
        almacen,
        cuenta,
        guion=lambda p: SalidaAgente(tipo="conversacional", burbujas=["Hola Ana 😊", "¿Qué taller buscas?"]),
    )
    escribir(almacen, "hola")
    assert await turnos.una_vez(modo="agente") is True
    filas = salidas(almacen)
    assert [f["texto"] for f in filas] == ["Hola Ana 😊", "¿Qué taller buscas?"]
    assert all(f["no_antes_de"] is not None and f["modelo"] == Agente.MODELO for f in filas)
    with almacen.conexion() as conn:
        m = conn.execute("SELECT resultado,burbujas FROM agente_medicion").fetchone()
    assert m == {"resultado": "MODELO", "burbujas": 2} and len(modelo.peticiones) == 1


async def test_con_el_agente_apagado_en_el_numero_el_turno_es_el_de_siempre(almacen, cuenta):
    turnos, modelo = preparar(almacen, cuenta, encendido=False)
    almacen.ingresar([entrada("m1", "hola")])
    assert await turnos.una_vez() is True
    filas = salidas(almacen)
    assert len(filas) == 1 and filas[0]["no_antes_de"] is None and filas[0]["modelo"] != Agente.MODELO
    assert modelo.peticiones == []


async def test_sin_el_agente_instalado_el_turno_es_identico(almacen, cuenta):
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    assert turnos.agente is None
    almacen.ingresar([entrada("m1", "hola")])
    assert await turnos.una_vez() is True
    esperado = salidas(almacen)
    assert len(esperado) == 1 and esperado[0]["modelo"] != Agente.MODELO


async def test_el_codigo_de_una_campana_en_el_mensaje_sigue_mandando(almacen, cuenta):
    turnos, modelo = preparar(almacen, cuenta)
    escribir(almacen, "hola quiero info (c:abcd2345)")
    assert await turnos.una_vez(modo="agente") is True
    assert modelo.peticiones == []


async def test_sin_instrucciones_de_la_marca_el_agente_no_atiende(almacen, cuenta):
    turnos, modelo = preparar(almacen, cuenta, instrucciones="")
    escribir(almacen, "hola")
    assert await turnos.una_vez(modo="agente") is True
    assert modelo.peticiones == [] and salidas(almacen)[0]["modelo"] != Agente.MODELO


async def test_un_mensaje_que_entra_durante_la_llamada_descarta_el_turno(almacen, cuenta):
    def guion(p):
        almacen.ingresar([entrada("m2", "y otra cosa")])
        return SalidaAgente(tipo="conversacional", burbujas=["Respuesta vieja"])

    turnos, _ = preparar(almacen, cuenta, guion=guion)
    escribir(almacen, "hola")
    assert await turnos.una_vez(modo="agente") is True
    assert salidas(almacen) == []
    with almacen.conexion() as conn:
        assert conn.execute("SELECT resultado FROM agente_medicion").fetchone()["resultado"] == "DESCARTADO"


async def test_si_el_trabajador_del_agente_no_atiende_el_general_responde_en_respaldo(almacen, cuenta):
    turnos, modelo = preparar(almacen, cuenta)
    escribir(almacen, "hola", 120)
    assert await turnos.una_vez() is True  # el worker general, modo="general"
    filas = salidas(almacen)
    assert len(filas) == 1 and filas[0]["derivacion"] is True and modelo.peticiones == []


@pytest.mark.parametrize("modo", ["apagado"])
async def test_con_el_modo_global_apagado_el_trabajador_del_agente_no_toma_nada(almacen, cuenta, modo):
    turnos, _ = preparar(almacen, cuenta, modo=modo)
    almacen.ingresar([entrada("m1", "hola")])
    assert await turnos.una_vez(modo="agente") is False


def test_si_el_modelo_falla_en_plena_venta_pasa_al_equipo_sin_volver_al_menu(almacen, cuenta):
    turnos, _ = preparar(almacen, cuenta)
    config = {"textos": {"pase_humano": "El equipo te ayudará con el evento."}}
    turno = {
        "cuenta_proposito": "EVENTOS",
        "historial": [
            {"direccion": "ENTRANTE", "texto": "Necesito información"},
            {"direccion": "SALIENTE", "texto": "¿Prefieres tarjeta o Yape?"},
            {"direccion": "ENTRANTE", "texto": "Yape"},
        ],
    }
    p = turnos.agente.respaldo("timeout", turno, config, {})
    assert p.derivar and p.contenido_final is None
    assert p.burbujas == [config["textos"]["pase_humano"]]
    assert p.medicion["resultado"] == "RESPALDO" and p.medicion["motivo"] == "timeout"
    assert turnos.agente.respaldo("timeout", {}, config, {}).contenido_final is not None
