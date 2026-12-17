"""Spec 048 (FR-001 a FR-003): `GET /v1/conversaciones/{id}/mensajes/{mensaje_id}/medio`."""

import base64
import os

import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.medio_consola import Archivo, CacheDeMedios
from renaser_conversacion.dominio.modelos import Entrada, ahora
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.medios import (
    CanalMediosFake,
    MedioDescargado,
    MedioExcedido,
    en_vivo_desde,
)

TELEFONO = "51999999001"
PNG = b"\x89PNG\r\n\x1a\nfake"


def mensaje_con_medio(almacen, provider, tipo, datos, telefono=TELEFONO):
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa="111",
                provider_message_id=provider,
                remitente=telefono,
                tipo=tipo,
                texto=datos.get("caption") or "",
                timestamp=ahora().replace(microsecond=0),
                contenido={"type": tipo, tipo: datos},
            )
        ]
    )
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT m.id AS mid,m.conversacion_id AS cid FROM mensaje m WHERE m.provider_message_id=%s""",
            (provider,),
        ).fetchone()


@pytest.fixture
def canal():
    return CanalMediosFake(
        {
            "img1": MedioDescargado(PNG, "image/png"),
            "stk1": MedioDescargado(b"RIFFwebp", "image/webp"),
            "doc1": MedioDescargado(b"%PDF-1.4", "application/pdf"),
            "vid1": MedioDescargado(b"\x00" * 20, "video/mp4"),
        },
        {"grande": MedioExcedido()},
    )


@pytest.fixture
def api(almacen, cuenta, canal):
    app = crear_app(almacen.settings, almacen)
    app.state.canal_medios = canal
    with TestClient(app) as client:
        yield client


@pytest.fixture
def consola(almacen, cuenta):
    token = Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["chat:read"], [cuenta["id"]])
    return {"Authorization": "Bearer " + token}


def ruta(m):
    return f"/v1/conversaciones/{m['cid']}/mensajes/{m['mid']}/medio"


def test_una_imagen_se_devuelve_con_su_tipo(almacen, cuenta, api, consola, canal):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1", "mime_type": "image/png"})
    r = api.get(ruta(m), headers=consola)
    assert (r.status_code, r.content, r.headers["content-type"]) == (200, PNG, "image/png")
    assert "content-disposition" not in r.headers
    assert canal.llamadas == [("111", "img1")]


def test_un_sticker_se_devuelve_como_imagen(almacen, cuenta, api, consola):
    m = mensaje_con_medio(almacen, "w1", "sticker", {"id": "stk1", "mime_type": "image/webp"})
    r = api.get(ruta(m), headers=consola)
    assert (r.status_code, r.headers["content-type"]) == (200, "image/webp")


def test_un_video_y_un_audio_se_devuelven(almacen, cuenta, api, consola):
    v = mensaje_con_medio(almacen, "w1", "video", {"id": "vid1", "mime_type": "video/mp4"})
    assert api.get(ruta(v), headers=consola).headers["content-type"] == "video/mp4"


def test_un_documento_trae_su_nombre_de_archivo(almacen, cuenta, api, consola):
    # El PDF es el único documento que se abre en el navegador (inline); los demás se descargan.
    m = mensaje_con_medio(almacen, "w1", "document", {"id": "doc1", "filename": 'Boleta "marzo".pdf'})
    r = api.get(ruta(m), headers=consola)
    assert r.status_code == 200 and r.headers["content-type"] == "application/pdf"
    assert r.headers["content-disposition"].startswith('inline; filename="Boleta _marzo_.pdf"')
    assert "filename*=UTF-8''" in r.headers["content-disposition"]


def test_un_mensaje_saliente_no_tiene_archivo(almacen, cuenta, api, consola):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE mensaje SET direccion='SALIENTE',secuencia=secuencia+100,revision=revision+1 WHERE id=%s",
            (m["mid"],),
        )
    r = api.get(ruta(m), headers=consola)
    assert r.status_code == 404 and r.json()["code"] == "medio_no_disponible"


def test_un_mensaje_de_otra_conversacion_es_404(almacen, cuenta, api, consola):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    otra = mensaje_con_medio(almacen, "w2", "image", {"id": "img1"}, telefono="51999999002")
    r = api.get(f"/v1/conversaciones/{otra['cid']}/mensajes/{m['mid']}/medio", headers=consola)
    assert r.status_code == 404 and r.json()["code"] == "medio_no_disponible"


def test_un_mensaje_de_texto_no_tiene_archivo(almacen, cuenta, api, consola):
    almacen.ingresar(
        [
            Entrada(
                cuenta_externa="111",
                provider_message_id="t1",
                remitente=TELEFONO,
                tipo="text",
                texto="hola",
                timestamp=ahora().replace(microsecond=0),
                contenido={"type": "text", "text": {"body": "hola"}},
            )
        ]
    )
    with almacen.conexion() as conn:
        m = conn.execute("SELECT id AS mid,conversacion_id AS cid FROM mensaje").fetchone()
    assert api.get(ruta(m), headers=consola).status_code == 404


def test_sin_credencial_es_401_y_con_otro_ambito_es_403(almacen, cuenta, api):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    assert api.get(ruta(m)).status_code == 401
    otra = almacen.crear_cuenta("otro-ambito", "999", "NUEVO")
    ajena = Autenticacion(almacen).alta_servicio("otro-ambito", ["chat:read"], [otra["id"]])
    assert api.get(ruta(m), headers={"Authorization": "Bearer " + ajena}).status_code == 403


def test_un_archivo_que_pasa_el_tope_es_413(almacen, cuenta, api, consola):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "grande"})
    r = api.get(ruta(m), headers=consola)
    assert r.status_code == 413 and r.json()["code"] == "medio_excedido"


def test_un_video_pasa_sin_guardarse_y_sin_el_tope_de_16_mb(almacen, cuenta, api, consola, canal):
    class Tope(CanalMediosFake):
        topes = []

        async def descargar(self, cuenta_externa, media_id, max_bytes, token=None):
            self.topes.append(max_bytes)
            return MedioDescargado(b"x", "image/png")

        async def abrir(self, cuenta_externa, media_id, max_bytes, token=None):
            self.topes.append(max_bytes)
            return en_vivo_desde(MedioDescargado(b"\x00" * 20, "video/mp4"))

    api.app.state.canal_medios = Tope()
    api.get(ruta(mensaje_con_medio(almacen, "w1", "image", {"id": "a"})), headers=consola)
    api.get(ruta(mensaje_con_medio(almacen, "w2", "video", {"id": "b"})), headers=consola)
    assert Tope.topes == [16 * 1024 * 1024, 2048 * 1024 * 1024]
    # No queda en la caché: se vuelve a pedir.
    api.get(ruta(mensaje_con_medio(almacen, "w3", "video", {"id": "c"})), headers=consola)
    assert len(Tope.topes) == 3


def test_meta_sin_el_archivo_es_404(almacen, cuenta, api, consola):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "ya-no-esta"})
    r = api.get(ruta(m), headers=consola)
    assert r.status_code == 404 and r.json()["code"] == "medio_no_disponible"


def test_sin_canal_configurado_es_503(almacen, cuenta, api, consola):
    api.app.state.canal_medios = None
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    assert api.get(ruta(m), headers=consola).status_code == 503


ENLACE = "https://api.ycloud.com/v2/whatsapp/media/download/592623615738103?sig=firma&payload=carga"


def por_ycloud(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute("UPDATE cuenta_canal SET via='ycloud',revision=revision+1 WHERE id=%s", (cuenta["id"],))


def test_un_numero_de_ycloud_baja_el_archivo_por_su_enlace(almacen, cuenta, api, consola, canal):
    por_ycloud(almacen, cuenta)
    ycloud = CanalMediosFake({ENLACE: MedioDescargado(b"%PDF-1.7", "application/pdf")})
    api.app.state.ycloud_medios = ycloud
    m = mensaje_con_medio(
        almacen, "w1", "document", {"id": "592623615738103", "link": ENLACE, "filename": "temario.pdf"}
    )
    r = api.get(ruta(m), headers=consola)
    assert (r.status_code, r.content, r.headers["content-type"]) == (200, b"%PDF-1.7", "application/pdf")
    assert r.headers["content-disposition"].startswith('inline; filename="temario.pdf"')
    assert ycloud.llamadas == [("ycloud", ENLACE)] and canal.llamadas == []
    assert "sig=" not in r.text and "api.ycloud.com" not in str(r.headers)


def test_un_numero_de_ycloud_sin_enlace_o_sin_el_archivo_es_404(almacen, cuenta, api, consola):
    por_ycloud(almacen, cuenta)
    api.app.state.ycloud_medios = CanalMediosFake({})
    sin_enlace = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    vencido = mensaje_con_medio(almacen, "w2", "image", {"id": "img2", "link": ENLACE})
    for m in (sin_enlace, vencido):
        r = api.get(ruta(m), headers=consola)
        assert r.status_code == 404 and r.json()["code"] == "medio_no_disponible"


def test_un_numero_de_ycloud_sin_clave_configurada_es_503(almacen, cuenta, api, consola):
    por_ycloud(almacen, cuenta)
    api.app.state.ycloud_medios = None
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1", "link": ENLACE})
    assert api.get(ruta(m), headers=consola).status_code == 503


def test_el_token_propio_del_numero_se_usa_y_no_sale_en_la_respuesta(almacen, cuenta, api, consola):
    from renaser_conversacion.infraestructura.cifrado import cifrar

    visto = []
    clave = SecretStr(base64.b64encode(os.urandom(32)).decode())
    almacen.settings = almacen.settings.model_copy(update={"clave_tokens": clave})

    class Espia(CanalMediosFake):
        async def descargar(self, cuenta_externa, media_id, max_bytes, token=None):
            visto.append(token)
            return MedioDescargado(PNG, "image/png")

    api.app.state.canal_medios = Espia()
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET token_cifrado=%s,revision=revision+1 WHERE id=%s",
            (cifrar(clave.get_secret_value(), "token-propio-secreto"), cuenta["id"]),
        )
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    r = api.get(ruta(m), headers=consola)
    assert visto == ["token-propio-secreto"]
    assert "token-propio-secreto" not in r.text and "token-propio-secreto" not in str(r.headers)


def test_el_segundo_pedido_sale_de_la_cache_sin_bajar_otra_vez(almacen, cuenta, api, consola, canal):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    api.get(ruta(m), headers=consola)
    assert api.get(ruta(m), headers=consola).content == PNG
    assert canal.llamadas == [("111", "img1")]


def test_la_cache_no_se_salta_la_autorizacion(almacen, cuenta, api, consola):
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "img1"})
    assert api.get(ruta(m), headers=consola).status_code == 200
    assert api.get(ruta(m)).status_code == 401


# --- seguridad: nada activo se sirve inline ---------------------------------------------------------------
CSP = "sandbox; default-src 'none'"


def con_canal(api, mime, datos=b"<x/>"):
    api.app.state.canal_medios = CanalMediosFake({"m": MedioDescargado(datos, mime)})


@pytest.mark.parametrize(
    "mime",
    [
        "image/svg+xml",
        "text/html",
        "application/xhtml+xml",
        "text/plain",
        "application/javascript",
        "image/x-icon",
    ],
)
def test_lo_que_no_esta_en_la_lista_sale_como_octet_stream_y_attachment(almacen, cuenta, api, consola, mime):
    con_canal(api, mime, b"<script>alert(1)</script>")
    m = mensaje_con_medio(almacen, "w1", "image", {"id": "m", "mime_type": mime})
    r = api.get(ruta(m), headers=consola)
    assert r.status_code == 200
    assert r.headers["content-type"] == "application/octet-stream"
    assert r.headers["content-disposition"].startswith("attachment")
    assert r.headers["x-content-type-options"] == "nosniff"
    assert r.headers["content-security-policy"] == CSP


@pytest.mark.parametrize(
    ("mime", "tipo"),
    [
        ("image/png", "image"),
        ("image/jpeg", "image"),
        ("image/webp", "sticker"),
        ("image/gif", "image"),
        ("video/mp4", "video"),
        ("video/3gpp", "video"),
        ("audio/ogg", "audio"),
        ("audio/mpeg", "audio"),
        ("audio/mp4", "audio"),
        ("audio/aac", "audio"),
        ("audio/amr", "audio"),
    ],
)
def test_los_tipos_permitidos_salen_inline_con_nosniff_y_csp(almacen, cuenta, api, consola, mime, tipo):
    con_canal(api, mime)
    m = mensaje_con_medio(almacen, "w1", tipo, {"id": "m", "mime_type": mime})
    r = api.get(ruta(m), headers=consola)
    assert r.headers["content-type"] == mime
    assert "attachment" not in r.headers.get("content-disposition", "")
    assert r.headers["x-content-type-options"] == "nosniff"
    assert r.headers["content-security-policy"] == CSP


def test_el_pdf_sale_inline_con_su_nombre(almacen, cuenta, api, consola):
    con_canal(api, "application/pdf", b"%PDF-1.4")
    m = mensaje_con_medio(almacen, "w1", "document", {"id": "m", "filename": "boleta.pdf"})
    r = api.get(ruta(m), headers=consola)
    assert r.headers["content-type"] == "application/pdf"
    assert r.headers["content-disposition"].startswith('inline; filename="boleta.pdf"')
    assert r.headers["x-content-type-options"] == "nosniff"


@pytest.mark.parametrize(
    "mime",
    [
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/zip",
        "image/png",
    ],
)
def test_un_documento_que_no_es_pdf_siempre_se_descarga(almacen, cuenta, api, consola, mime):
    con_canal(api, mime, b"PK")
    m = mensaje_con_medio(almacen, "w1", "document", {"id": "m", "filename": 'informe "final".docx'})
    r = api.get(ruta(m), headers=consola)
    assert r.headers["content-disposition"].startswith('attachment; filename="informe _final_.docx"')
    assert r.headers["x-content-type-options"] == "nosniff"
    assert r.headers["content-security-policy"] == CSP


def test_un_documento_html_sin_nombre_sale_como_attachment_con_nombre_generico(almacen, cuenta, api, consola):
    con_canal(api, "text/html")
    m = mensaje_con_medio(almacen, "w1", "document", {"id": "m"})
    r = api.get(ruta(m), headers=consola)
    assert r.headers["content-type"] == "application/octet-stream"
    assert r.headers["content-disposition"].startswith('attachment; filename="archivo"')


# --- la caché sola ----------------------------------------------------------------------------------
def test_la_cache_vence_y_respeta_el_tope_de_bytes():
    hora = [0.0]
    cache = CacheDeMedios(tope_bytes=10, vigencia_s=60, reloj=lambda: hora[0])
    cache.guardar("a", Archivo(b"1234", "x/y"))
    cache.guardar("b", Archivo(b"1234", "x/y"))
    assert cache.leer("a") is not None  # la usa: queda como la más reciente
    cache.guardar("c", Archivo(b"1234", "x/y"))  # pasa de 10 bytes: sale la menos usada (b)
    assert cache.leer("b") is None and cache.leer("a") and cache.leer("c")
    cache.guardar("enorme", Archivo(b"x" * 11, "x/y"))
    assert cache.leer("enorme") is None
    hora[0] = 61
    assert cache.leer("a") is None
