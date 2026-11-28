"""Envíos por número: cada cuenta usa su token y solo un número ACTIVO contesta o envía (spec 025)."""

import base64
import os

from conftest import entrada
from psycopg.types.json import Jsonb
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import Propuesta, digest, nuevo_id
from renaser_conversacion.infraestructura.cifrado import cifrar
from renaser_conversacion.infraestructura.meta import MetaFake, RechazoCanal
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador

CLAVE = base64.b64encode(os.urandom(32)).decode()


class CanalQueRegistra(MetaFake):
    """Anota con qué token salió cada envío y por qué número."""

    def __init__(self, rechazo: str | None = None):
        super().__init__()
        self.rechazo = rechazo
        self.salidas: list[tuple[str, str | None]] = []

    def enviar(self, envio: dict) -> str:
        self.salidas.append((envio["cuenta_externa"], envio.get("token")))
        if self.rechazo:
            raise RechazoCanal(self.rechazo)
        return super().enviar(envio)


def con_clave(almacen):
    """El almacén con la clave de tokens: el despachador lee los ajustes de `almacen.settings`."""
    almacen.settings = almacen.settings.model_copy(update={"clave_tokens": SecretStr(CLAVE)})
    return almacen


def numero_de_kelin(almacen, cuenta, token="token-de-kelin", **extra):
    kelin = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    columnas = {"nombre": "Kelin Merma", "token_cifrado": cifrar(CLAVE, token) if token else None} | extra
    with almacen.conexion() as conn:
        asignacion = ",".join(f"{c}=%s" for c in columnas)
        return conn.execute(
            f"UPDATE cuenta_canal SET {asignacion},revision=revision+1 WHERE id=%s RETURNING *",
            (*columnas.values(), kelin["id"]),
        ).fetchone()


def contestar(almacen, cuenta_externa, texto="hola"):
    almacen.ingresar([entrada(f"m-{cuenta_externa}-{nuevo_id()}", texto, cuenta_externa=cuenta_externa)])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert turno is not None
    assert cola.completar(turno, Propuesta(respuesta="demo"), "fake")


def estado_envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT estado,motivo FROM envio ORDER BY created_at").fetchall()


def test_cada_numero_envia_con_su_token_y_el_principal_con_el_global(almacen, cuenta):
    con_clave(almacen)
    numero_de_kelin(almacen, cuenta)
    contestar(almacen, "222")
    contestar(almacen, "111", "otra persona")
    canal = CanalQueRegistra()
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez() and despachador.una_vez()
    assert canal.salidas == [("222", "token-de-kelin"), ("111", None)]


def test_un_token_que_no_se_descifra_no_sale_con_el_global(almacen, cuenta):
    con_clave(almacen)
    numero_de_kelin(almacen, cuenta)
    contestar(almacen, "222")
    # Se rota la clave: el token guardado ya no se puede leer.
    almacen.settings = almacen.settings.model_copy(
        update={"clave_tokens": SecretStr(base64.b64encode(os.urandom(32)).decode())}
    )
    canal = CanalQueRegistra()
    assert Despachador(almacen, canal).una_vez()
    assert canal.salidas == []
    assert estado_envios(almacen) == [{"estado": "RECHAZADO", "motivo": "token_no_descifrable"}]


def test_solo_un_numero_activo_abre_turnos(almacen, cuenta):
    con_clave(almacen)
    kelin = numero_de_kelin(almacen, cuenta)
    for estado in ("POR_CONECTAR", "PAUSADO", "DESCONECTADO"):
        with almacen.conexion() as conn:
            conn.execute(
                "UPDATE cuenta_canal SET estado=%s,revision=revision+1 WHERE id=%s", (estado, kelin["id"])
            )
        almacen.ingresar([entrada(f"m-{estado}", "hola", cuenta_externa="222")])
        # Los mensajes se guardan, pero no abren turno.
        assert Cola(almacen).tomar() is None
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM mensaje").fetchone()["n"] == 3
        conn.execute(
            "UPDATE cuenta_canal SET estado='ACTIVO',revision=revision+1 WHERE id=%s", (kelin["id"],)
        )
    assert Cola(almacen).tomar() is not None


def test_un_numero_que_deja_de_estar_activo_no_envia_lo_pendiente(almacen, cuenta):
    con_clave(almacen)
    kelin = numero_de_kelin(almacen, cuenta)
    contestar(almacen, "222")
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET estado='PAUSADO',revision=revision+1 WHERE id=%s", (kelin["id"],)
        )
    canal = CanalQueRegistra()
    assert Despachador(almacen, canal).una_vez()
    assert canal.salidas == []
    assert estado_envios(almacen) == [{"estado": "RECHAZADO", "motivo": "numero_no_activo"}]


def como_plantilla(almacen, ambito, cuenta_id, nombre="recordatorio_demo"):
    """El envío pendiente pasa a ser un recordatorio con plantilla, fuera de la ventana de 24 h."""
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE autorizacion_envio SET finalidad='TRAMITE',evidencia=%s,revision=revision+1",
            (Jsonb({"texto": "Acepto recordatorios", "version": "v1", "origen": "WHATSAPP"}),),
        )
        grant = conn.execute("SELECT * FROM autorizacion_envio").fetchone()
        contenido = {"type": "template", "name": nombre, "language": "es", "variables": {}}
        conn.execute("UPDATE conversacion SET ultima_entrada=now()-interval '2 days',revision=revision+1")
        revision = conn.execute("SELECT revision FROM conversacion").fetchone()["revision"]
        conn.execute(
            """UPDATE envio SET origen='AGENDA',contenido=%s,payload_hash=%s,autorizacion=%s,
            expected_revision=%s,revision=revision+1""",
            (
                Jsonb(contenido),
                digest(contenido),
                Jsonb({"id": str(grant["id"]), "revision": grant["revision"]}),
                revision,
            ),
        )


def aprobar(almacen, ambito, cuenta_id, nombre="recordatorio_demo"):
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
            variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','TRAMITE',
            '{}','fixture',now()+interval '1 day')""",
            (nuevo_id(), ambito, cuenta_id, nombre),
        )


def test_la_plantilla_de_renaser_no_sale_por_el_numero_de_kelin(almacen, cuenta):
    con_clave(almacen)
    kelin = numero_de_kelin(almacen, cuenta)
    contestar(almacen, "222")
    aprobar(almacen, cuenta["ambito"], cuenta["id"])  # solo existe en la cuenta de Renaser
    como_plantilla(almacen, cuenta["ambito"], kelin["id"])
    canal = CanalQueRegistra()
    assert Despachador(almacen, canal).una_vez()
    assert canal.salidas == []  # no se intenta por ningún número
    assert estado_envios(almacen) == [
        {"estado": "RECHAZADO", "motivo": "Falta la plantilla en la cuenta de Kelin Merma"}
    ]


def test_si_meta_dice_que_la_plantilla_no_existe_en_esa_cuenta_no_se_reintenta(almacen, cuenta):
    con_clave(almacen)
    kelin = numero_de_kelin(almacen, cuenta)
    contestar(almacen, "222")
    aprobar(almacen, cuenta["ambito"], kelin["id"])
    como_plantilla(almacen, cuenta["ambito"], kelin["id"])
    canal = CanalQueRegistra(rechazo="plantilla_inexistente")
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez()
    assert not despachador.una_vez()
    assert canal.salidas == [("222", "token-de-kelin")]
    assert estado_envios(almacen) == [
        {"estado": "RECHAZADO", "motivo": "Falta la plantilla en la cuenta de Kelin Merma"}
    ]


def test_sin_nombre_la_plantilla_inexistente_conserva_su_motivo(almacen, cuenta):
    contestar(almacen, "111")
    aprobar(almacen, cuenta["ambito"], cuenta["id"])
    como_plantilla(almacen, cuenta["ambito"], cuenta["id"])
    canal = CanalQueRegistra(rechazo="plantilla_inexistente")
    assert Despachador(almacen, canal).una_vez()
    assert estado_envios(almacen) == [{"estado": "RECHAZADO", "motivo": "plantilla_inexistente"}]


class CanalQueGuardaElTexto(MetaFake):
    def __init__(self):
        super().__init__()
        self.contenidos: list[dict] = []

    def enviar(self, envio: dict) -> str:
        self.contenidos.append(envio["contenido"])
        return super().enviar(envio)


def contestar_con(almacen, cuenta_externa, respuesta):
    almacen.ingresar([entrada(f"m-{cuenta_externa}-{nuevo_id()}", "hola", cuenta_externa=cuenta_externa)])
    cola = Cola(almacen)
    turno = cola.tomar()
    assert turno is not None
    assert cola.completar(turno, Propuesta(respuesta=respuesta), "fake")


def test_asistente_se_resuelve_al_despachar_y_el_historial_lo_guarda_resuelto(almacen, cuenta):
    con_clave(almacen)
    numero_de_kelin(almacen, cuenta, asistente_nombre="Mía")
    contestar_con(almacen, "222", "Soy {asistente}. ¿En qué te ayudo?")
    canal = CanalQueGuardaElTexto()
    assert Despachador(almacen, canal).una_vez()
    assert canal.contenidos[0]["body"] == "Soy Mía. ¿En qué te ayudo?"
    with almacen.conexion() as conn:
        mensaje = conn.execute("SELECT texto, contenido FROM mensaje WHERE direccion='SALIENTE'").fetchone()
    assert mensaje["texto"] == "Soy Mía. ¿En qué te ayudo?"
    assert mensaje["contenido"]["body"] == "Soy Mía. ¿En qué te ayudo?"


def test_cambiar_el_nombre_aplica_a_la_siguiente_conversacion(almacen, cuenta):
    con_clave(almacen)
    kelin = numero_de_kelin(almacen, cuenta, asistente_nombre="Mía")
    contestar_con(almacen, "222", "Soy {asistente}.")
    canal = CanalQueGuardaElTexto()
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez()
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET asistente_nombre='Luz', revision=revision+1 WHERE id=%s", (kelin["id"],)
        )
    contestar_con(almacen, "222", "Soy {asistente}.")
    assert despachador.una_vez()
    assert [c["body"] for c in canal.contenidos] == ["Soy Mía.", "Soy Luz."]


def test_sin_nombre_dice_el_asistente_y_sin_variable_no_cambia_nada(almacen, cuenta):
    con_clave(almacen)
    numero_de_kelin(almacen, cuenta)
    contestar_con(almacen, "222", "Soy {asistente}.")
    contestar_con(almacen, "111", "Texto de Valeria, sin variable.")
    canal = CanalQueGuardaElTexto()
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez() and despachador.una_vez()
    assert sorted(c["body"] for c in canal.contenidos) == [
        "Soy el asistente.",
        "Texto de Valeria, sin variable.",
    ]
