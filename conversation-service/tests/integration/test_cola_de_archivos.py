"""Spec 053: los archivos que esperan en la cola cuando la persona escribe, y dos saliendo a la vez."""

import asyncio
import random
import threading
import time
from collections import defaultdict

import pytest
from conftest import entrada
from test_api_conversaciones import cliente, operador, tomar  # noqa: F401
from test_archivos_del_chat import contenido, mandar, pedido, preparar
from test_bot_de_respaldo import eco

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.main import ARCHIVOS_A_LA_VEZ, filas_de_archivos


def texto(cuerpo):
    return {"type": "text", "body": cuerpo}


def foto(nombre):
    return contenido(nuevo_id(), caption=nombre)


def nombre_de(cont):
    return cont.get("body") or cont["caption"]


def encolar(cliente, c, t, *contenidos):  # noqa: F811
    for cont in contenidos:
        r = mandar(cliente, c, pedido(cliente, c, t, cont))
        assert r.status_code == 202, r.text


def escribe(almacen, cual, dice="gracias!", telefono="51999999001"):
    almacen.ingresar([entrada(cual, dice, remitente=telefono)])


def sql(almacen, consulta, *datos):
    """Pone la base en un estado de prueba, sin los controles de revisión creciente."""
    with almacen.conexion() as conn:
        conn.execute("SET LOCAL session_replication_role=replica")
        conn.execute(consulta, datos)


def como_quedaron(almacen):
    with almacen.conexion() as conn:
        filas = conn.execute("SELECT contenido,estado,motivo FROM envio ORDER BY created_at").fetchall()
    return {nombre_de(f["contenido"]): f["motivo"] or f["estado"] for f in filas}


def despachar_todo(almacen):
    """Las dos filas, por turnos, hasta que no quede nada. Devuelve lo que salió, en orden."""
    canal = MetaFake()
    filas = [Despachador(almacen, canal, archivos=a) for a in (True, False)]
    while any([f.una_vez() for f in filas]):
        pass
    return [nombre_de(x) for x in canal.enviados.values()]


def test_la_persona_escribe_dos_veces_y_la_cola_sale_completa_y_en_orden(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("1"), foto("2"), texto("3"), foto("4"), texto("5"))
    escribe(almacen, "e1")
    escribe(almacen, "e2")
    assert despachar_todo(almacen) == ["1", "2", "3", "4", "5"]


def test_lo_que_el_equipo_agrega_despues_tambien_va_detras(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("1"), foto("2"))
    escribe(almacen, "e1")
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    encolar(cliente, c, tomar(cliente, c), texto("3"), foto("4"))
    escribe(almacen, "e2")
    assert despachar_todo(almacen) == ["1", "2", "3", "4"]


def test_los_textos_de_antes_del_archivo_tambien_siguen_y_en_orden(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, texto("uno"), texto("dos"), foto("foto"), texto("tres"))
    Despachador(almacen, MetaFake(), archivos=False).una_vez()
    escribe(almacen, "e1")
    escribe(almacen, "e2")
    assert despachar_todo(almacen) == ["dos", "foto", "tres"]
    assert set(como_quedaron(almacen).values()) == {"ACEPTADO"}


def test_una_cola_solo_de_textos_se_anula_como_siempre(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("ya salió"))
    assert despachar_todo(almacen) == ["ya salió"]
    encolar(cliente, c, t, texto("uno"), texto("dos"))
    escribe(almacen, "e1")
    assert despachar_todo(almacen) == []
    assert como_quedaron(almacen) == {
        "ya salió": "ACEPTADO",
        "uno": "revision_obsoleta",
        "dos": "revision_obsoleta",
    }


@pytest.mark.parametrize("espera_humano_s", [0, 3600])
def test_con_el_celular_en_pausa_la_cola_sale_y_el_bot_no_se_mete(almacen, cuenta, cliente, espera_humano_s):  # noqa: F811
    """Las dos cosas del mismo ingreso: la pausa del celular y el bot de respaldo (#170), y la cola."""
    sql(almacen, "UPDATE cuenta_canal SET espera_humano_s=%s,revision=revision+1", espera_humano_s)
    c, _ = preparar(almacen, cliente)
    # El dueño contesta desde el celular; después alguien toma el chat en el CRM y manda.
    almacen.ingresar([], ecos=[eco("Hola, ya te mando las fotos", "k1")])
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    assert c["atencion"] == "TOMADA" and c["celular_hasta"] > ahora()
    encolar(cliente, c, tomar(cliente, c), texto("uno"), foto("foto"), texto("dos"))
    escribe(almacen, "e1")
    escribe(almacen, "e2")
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    # Sin bot de respaldo, lo que llega en la pausa queda atendido; con él, espera su hora.
    atendido = c["procesada_hasta"] == c["ultima_entrada_secuencia"]
    assert atendido == (espera_humano_s == 0)
    assert Cola(almacen).tomar() is None
    assert despachar_todo(almacen) == ["uno", "foto", "dos"]
    assert c["atencion"] == "TOMADA" and c["operador_id"]


def test_el_texto_de_otro_chat_no_se_salva_por_un_archivo_ajeno(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    otro, u = preparar(almacen, cliente, "51999999002")
    encolar(cliente, c, t, foto("ajena"))
    encolar(cliente, otro, u, texto("solo"))
    escribe(almacen, "e1", telefono="51999999002")
    assert despachar_todo(almacen) == ["ajena"]


@pytest.mark.parametrize("estado", ["DESPACHANDO", "INCIERTO"])
def test_el_texto_espera_detras_de_un_archivo_que_ya_estaba_saliendo(almacen, cuenta, cliente, estado):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("foto"))
    sql(almacen, "UPDATE envio SET estado=%s,lease_until=now()+interval '1 minute',revision=2", estado)
    encolar(cliente, c, t, texto("detrás"))
    escribe(almacen, "e1")
    assert despachar_todo(almacen) == []
    sql(almacen, "UPDATE envio SET estado='ACEPTADO',revision=3 WHERE contenido ? 'archivo_id'")
    assert despachar_todo(almacen) == ["detrás"]


def test_lo_que_ya_estaba_anulado_no_revive(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("vieja"), texto("detrás"))
    sql(almacen, "UPDATE envio SET expected_revision=expected_revision-1,revision=revision+1")
    escribe(almacen, "e1")
    assert despachar_todo(almacen) == []
    assert set(como_quedaron(almacen).values()) == {"revision_obsoleta"}


def test_la_baja_frena_los_archivos_en_cola(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("foto"), texto("detrás"))
    escribe(almacen, "e1", "BAJA")
    canal = MetaFake()
    for archivos in (True, False, True, False):
        Despachador(almacen, canal, archivos=archivos).una_vez()
    assert not [x for x in canal.enviados.values() if x.get("caption") or x.get("body") == "detrás"]
    quedaron = como_quedaron(almacen)
    assert (quedaron["foto"], quedaron["detrás"]) == ("baja", "baja")


@pytest.mark.parametrize(
    ("cambio", "motivo"),
    [
        (
            "UPDATE conversacion SET ultima_entrada=now()-interval '25 hours',ultima_persona=NULL,"
            "secuencia=secuencia",
            None,
        ),
        ("UPDATE envio SET valid_until=now(),revision=revision+1", "solicitud_caducada"),
    ],
)
def test_la_ventana_y_el_vencimiento_frenan_igual(almacen, cuenta, cliente, cambio, motivo):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("foto"), texto("detrás"))
    escribe(almacen, "e1")
    sql(almacen, cambio)
    assert despachar_todo(almacen) == []
    motivos = set(como_quedaron(almacen).values())
    assert len(motivos) == 1 and "revision_obsoleta" not in motivos
    assert motivo is None or motivos == {motivo}


def test_el_tope_por_hora_frena_igual(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("1"), foto("2"))
    escribe(almacen, "e1")
    almacen.settings.manual_limit = 1
    assert despachar_todo(almacen) == ["1"]
    assert como_quedaron(almacen)["2"] == "tope"


def test_otra_persona_responsable_frena_antes_y_despues(almacen, cuenta, cliente):  # noqa: F811
    c, t = preparar(almacen, cliente)
    otra = Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "otra", "solo-pruebas-12345678", ["chat:read", "chat:send"], [cuenta["id"]]
    )
    encolar(cliente, c, t, foto("1"), foto("2"))
    escribe(almacen, "e1")
    sql(almacen, "UPDATE conversacion SET operador_id=%s,revision=revision", otra["id"])
    Despachador(almacen, MetaFake(), archivos=True).una_vez()
    assert como_quedaron(almacen)["1"] == "operador_no_responsable"
    escribe(almacen, "e2")
    assert despachar_todo(almacen) == []
    assert como_quedaron(almacen)["2"] == "revision_obsoleta"


@pytest.mark.parametrize("accion", ["DEVOLVER", "CERRAR"])
def test_devolver_y_cerrar_anulan_la_cola(almacen, cuenta, cliente, accion):  # noqa: F811
    c, t = preparar(almacen, cliente)
    encolar(cliente, c, t, foto("1"), texto("2"))
    escribe(almacen, "e1")
    with almacen.conexion() as conn:
        revision = conn.execute("SELECT revision FROM conversacion").fetchone()["revision"]
    r = cliente.post(
        f"/v1/conversaciones/{c['id']}/atencion",
        json={"action": accion, "expected_revision": revision},
        headers={"Idempotency-Key": str(nuevo_id())},
    )
    assert r.status_code == 200, r.text
    escribe(almacen, "e2")
    assert despachar_todo(almacen) == []
    assert set(como_quedaron(almacen).values()) == {"atencion_humana"}


def test_un_archivo_lento_no_deja_esperando_al_de_otro_chat(almacen, cuenta, cliente):  # noqa: F811
    lento, t = preparar(almacen, cliente)
    otro, u = preparar(almacen, cliente, "51999999002")
    encolar(cliente, lento, t, foto("lenta"), foto("detrás"))
    encolar(cliente, otro, u, foto("otra"))
    sigue, salieron = threading.Event(), []

    class Canal(MetaFake):
        def enviar(self, envio):
            if nombre_de(envio["contenido"]) == "lenta":
                assert sigue.wait(20)
            salieron.append(nombre_de(envio["contenido"]))
            return super().enviar(envio)

    async def correr():
        tareas = filas_de_archivos(almacen, Canal())
        try:
            for cuantos in (1, 3):
                async with asyncio.timeout(15):
                    while len(salieron) < cuantos:
                        await asyncio.sleep(0.02)
                if cuantos == 1:
                    # El segundo del chat lento no se adelanta aunque haya una fila libre.
                    await asyncio.sleep(1)
                    assert salieron == ["otra"]
                    sigue.set()
        finally:
            sigue.set()
            for tarea in tareas:
                tarea.cancel()

    asyncio.run(correr())
    assert salieron == ["otra", "lenta", "detrás"]


def test_dos_trabajadores_a_la_vez_uno_por_chat_y_en_orden(almacen, cuenta, cliente):  # noqa: F811
    chats = [preparar(almacen, cliente, f"5199999910{n}") for n in range(5)]
    esperado = {}
    for c, t in chats:
        cola = [foto("1"), foto("2"), texto("3"), foto("4"), texto("5"), foto("6")]
        encolar(cliente, c, t, *cola)
        esperado[c["id"]] = [nombre_de(x) for x in cola]
    candado, dos = threading.Lock(), threading.Event()
    salieron, dentro, juntos, choques = defaultdict(list), [], [], []

    class Canal(MetaFake):
        def enviar(self, envio):
            chat, es_archivo = envio["conversacion_id"], "archivo_id" in envio["contenido"]
            with candado:
                if chat in [x for x, _ in dentro]:
                    choques.append(chat)
                dentro.append((chat, es_archivo))
                juntos.append(sum(a for _, a in dentro))
                salieron[chat].append(nombre_de(envio["contenido"]))
                if juntos[-1] == 2:
                    dos.set()
            if es_archivo:
                # El primero espera al segundo: que coincidan no depende de lo cargada que esté la máquina.
                dos.wait(30)
            time.sleep(random.uniform(0.005, 0.03))
            with candado:
                dentro.remove((chat, es_archivo))
                return super().enviar(envio)

    canal, fin = Canal(), time.monotonic() + 60

    def trabajar(archivos):
        fila = Despachador(almacen, canal, archivos=archivos)
        while time.monotonic() < fin and sum(map(len, salieron.values())) < 6 * len(chats):
            fila.una_vez()

    hilos = [threading.Thread(target=trabajar, args=(a,)) for a in [True] * ARCHIVOS_A_LA_VEZ + [False]]
    for h in hilos:
        h.start()
    for h in hilos:
        h.join()
    assert salieron == esperado
    assert not choques and max(juntos) == ARCHIVOS_A_LA_VEZ == 2
    assert set(como_quedaron(almacen).values()) == {"ACEPTADO"}
