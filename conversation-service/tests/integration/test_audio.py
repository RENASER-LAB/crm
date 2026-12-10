"""T038: medios, formatos, límites, fallos y toma humana durante la transcripción.

Todo con dobles: canal de medios en memoria, STT falso y httpx.MockTransport. Ninguna prueba
descarga de Meta ni llama a un proveedor de transcripción.
"""

import asyncio
import io
import json
import os
import stat
import wave
from datetime import timedelta
from decimal import Decimal
from math import ceil

import httpx
import pytest
from conftest import entrada
from pydantic import SecretStr

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.api.webhook import interpretar
from renaser_conversacion.dominio.atencion import Atencion
from renaser_conversacion.dominio.contratos import ComandoAtencion
from renaser_conversacion.dominio.modelos import Entrada, ahora, nuevo_id
from renaser_conversacion.dominio.presupuesto import Presupuestos
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.medios import (
    ADJUNTO_DERIVADO,
    AUDIO_INCIERTO,
    BAJA_POR_AUDIO,
    MAX_BYTES,
    AlmacenMediosPrivado,
    CanalMediosFake,
    CanalMediosMeta,
    MedioDescargado,
    MedioExcedido,
    MedioNoDisponible,
    ProcesadorMedios,
    inspeccionar_audio,
)
from renaser_conversacion.infraestructura.transcripcion import (
    TranscriptorFake,
    TranscriptorOpenAI,
    confianza_segmentos,
    transcriptor_configurado,
)
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.turnos import Turnos

REMITENTE = "51999999001"


# --- Audio sintético -----------------------------------------------------------------------


def wav(segundos: float, rate: int = 8000) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(b"\0\0" * int(rate * segundos))
    return buf.getvalue()


def _pagina(payload: bytes, granulo: int, secuencia: int, tipo: int = 0, serial: int = 7) -> bytes:
    segmentos, n = [], len(payload)
    while n >= 255:
        segmentos.append(255)
        n -= 255
    segmentos.append(n)
    return (
        b"OggS"
        + bytes([0, tipo])
        + granulo.to_bytes(8, "little", signed=True)
        + serial.to_bytes(4, "little")
        + secuencia.to_bytes(4, "little")
        + b"\0\0\0\0"
        + bytes([len(segmentos)])
        + bytes(segmentos)
        + payload
    )


def ogg_opus(segundos: float, pre_skip: int = 312, relleno: int = 200) -> bytes:
    cabecera = b"OpusHead" + bytes([1, 1]) + pre_skip.to_bytes(2, "little") + (48000).to_bytes(4, "little")
    cabecera += b"\0\0\0"
    etiquetas = b"OpusTags" + (4).to_bytes(4, "little") + b"test" + (0).to_bytes(4, "little")
    return (
        _pagina(cabecera, 0, 0, 2)
        + _pagina(etiquetas, 0, 1)
        + _pagina(bytes(relleno), pre_skip + int(48000 * segundos), 2, 4)
    )


def ogg_vorbis() -> bytes:
    return _pagina(b"\x01vorbis" + bytes(30), 0, 0, 2) + _pagina(bytes(50), 48000, 1, 4)


def mp3(segundos: float) -> bytes:
    trama = b"\xff\xfb\x90\x00" + bytes(413)  # MPEG1 Layer III, 128 kbps, 44,1 kHz, 417 bytes
    return b"ID3\x03\x00\x00\x00\x00\x00\x00" + trama * ceil(segundos * 44100 / 1152)


# --- Apoyos --------------------------------------------------------------------------------


def nota(message_id="a1", media_id="1001", mime="audio/ogg; codecs=opus", tipo="audio", extra=None):
    detalle = {"id": media_id, "mime_type": mime} | (extra or {})
    if media_id is None:
        detalle.pop("id")
    return Entrada(
        cuenta_externa="111",
        provider_message_id=message_id,
        remitente=REMITENTE,
        tipo=tipo,
        texto="",
        timestamp=ahora().replace(microsecond=0),
        contenido={"from": REMITENTE, "id": message_id, "type": tipo, tipo: detalle},
    )


def medio(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM medio ORDER BY created_at DESC LIMIT 1").fetchone()


def salientes(almacen):
    with almacen.conexion() as conn:
        return [
            r["texto"]
            for r in conn.execute("SELECT texto FROM mensaje WHERE direccion='SALIENTE' ORDER BY secuencia")
        ]


def atencion(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"]


@pytest.fixture
def privado(tmp_path):
    return AlmacenMediosPrivado(tmp_path / "medios")


def procesador(almacen, privado, datos=None, mime="audio/ogg; codecs=opus", transcriptor=None, **kw):
    canal = kw.pop("canal", None) or CanalMediosFake({"1001": MedioDescargado(datos, mime)} if datos else {})
    stt = (
        transcriptor
        if transcriptor is not None
        else TranscriptorFake(por_defecto=("¿Cuál es el horario?", 0.95))
    )
    return ProcesadorMedios(almacen, canal, stt, privado, **kw)


# --- Inspección local ----------------------------------------------------------------------


@pytest.mark.parametrize(
    ("datos", "formato", "segundos"),
    [(ogg_opus(12.5), "ogg_opus", 12.5), (mp3(10), "mp3", 10.0), (wav(7), "wav", 7.0)],
)
def test_formatos_admitidos_se_miden_sobre_los_bytes(datos, formato, segundos):
    info = inspeccionar_audio(datos)
    assert info.formato == formato
    assert info.duracion == pytest.approx(segundos, abs=0.05)


@pytest.mark.parametrize(
    "datos",
    [b"#!AMR\n" + bytes(100), ogg_vorbis(), b"\x00\x00\x00\x18ftypM4A " + bytes(64), mp3(2) + b"basura"],
)
def test_formatos_no_admitidos_o_con_resto_desconocido_se_rechazan(datos):
    from renaser_conversacion.infraestructura.medios import AudioNoSoportado

    with pytest.raises(AudioNoSoportado):
        inspeccionar_audio(datos)


# --- Recorrido completo --------------------------------------------------------------------


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("datos", "mime"),
    [(ogg_opus(8), "audio/ogg; codecs=opus"), (mp3(5), "audio/mpeg"), (wav(3), "audio/wav")],
)
async def test_audio_admitido_se_transcribe_conserva_y_responde_con_conocimiento(
    almacen, cuenta, faq, privado, datos, mime
):
    almacen.ingresar([nota(mime=mime)])
    assert medio(almacen)["estado"] == "PENDIENTE"
    # Mientras el audio no está procesado, el turno no se entrega al modelo.
    assert Cola(almacen).tomar() is None
    worker = procesador(almacen, privado, datos, mime)
    assert await worker.una_vez()
    m = medio(almacen)
    assert m["estado"] == "TRANSCRITO" and m["transcripcion"] == "¿Cuál es el horario?"
    assert m["bytes"] == len(datos) and m["duracion"] <= 60 and m["costo"] == 0
    assert m["transcriptor"] == "fake-stt-v1" and m["expires_at"] > ahora()
    ruta = privado.raiz / m["clave_privada"]
    assert ruta.read_bytes() == datos
    assert stat.S_IMODE(os.stat(ruta).st_mode) == 0o600
    assert stat.S_IMODE(os.stat(privado.raiz).st_mode) == 0o700
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    assert salientes(almacen) == ["El horario ficticio de prueba es de 09:00 a 17:00."]
    assert atencion(almacen) == "AUTOMATICA"


@pytest.mark.asyncio
async def test_audio_por_webhook_conserva_solo_media_id_y_captura_con_evidencia(almacen, cuenta, privado):
    payload = {
        "object": "whatsapp_business_account",
        "entry": [
            {
                "changes": [
                    {
                        "field": "messages",
                        "value": {
                            "metadata": {"phone_number_id": "111"},
                            "messages": [
                                {
                                    "from": REMITENTE,
                                    "id": "wamid.audio1",
                                    "timestamp": str(int(ahora().timestamp())),
                                    "type": "audio",
                                    "audio": {
                                        "id": "1001",
                                        "mime_type": "audio/ogg; codecs=opus",
                                        "voice": True,
                                    },
                                }
                            ],
                        },
                    }
                ]
            }
        ],
    }
    entradas, acuses, cuentas = interpretar(json.loads(json.dumps(payload)))
    almacen.ingresar(entradas, acuses, cuentas)
    datos = ogg_opus(4)
    stt = TranscriptorFake({TranscriptorFake.huella(datos): ("Me llamo Rosa Quispe", 0.9)})
    assert await procesador(almacen, privado, datos, transcriptor=stt).una_vez()
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    with almacen.conexion() as conn:
        obs = conn.execute("SELECT campo,valor,evidencia FROM observacion").fetchall()
    assert obs == [{"campo": "nombre", "valor": "Rosa Quispe", "evidencia": "Me llamo Rosa Quispe"}]


@pytest.mark.asyncio
async def test_audio_mayor_a_60_segundos_se_rechaza_y_deriva(almacen, cuenta, privado):
    almacen.ingresar([nota(mime="audio/wav")])
    stt = TranscriptorFake()
    assert await procesador(almacen, privado, wav(61), "audio/wav", transcriptor=stt).una_vez()
    m = medio(almacen)
    assert (m["estado"], m["motivo"], m["clave_privada"]) == ("RECHAZADO", "audio_excede_60_s", None)
    assert not stt.llamadas and not list(privado.raiz.iterdir())
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    assert "60 segundos" in salientes(almacen)[0]
    # Una nota de voz no se pasa a una persona: se explica por qué y se pide escribirla (con el menú).
    assert atencion(almacen) == "AUTOMATICA"


@pytest.mark.asyncio
async def test_audio_mayor_a_10_mib_se_corta_en_la_descarga(almacen, cuenta, privado):
    almacen.ingresar([nota(mime="audio/wav")])
    grande = wav(1) + bytes(MAX_BYTES)
    stt = TranscriptorFake()
    assert await procesador(almacen, privado, grande, "audio/wav", transcriptor=stt).una_vez()
    assert (medio(almacen)["estado"], medio(almacen)["motivo"]) == ("RECHAZADO", "audio_excede_10_mib")
    assert not stt.llamadas and not list(privado.raiz.iterdir())


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("datos", "declarado", "motivo", "descarga"),
    [
        (b"#!AMR\n" + bytes(100), "audio/amr", "formato_no_soportado", False),
        (b"#!AMR\n" + bytes(100), "audio/ogg; codecs=opus", "formato_no_soportado", True),
        (ogg_vorbis(), "audio/ogg", "formato_no_soportado", True),
        (wav(2), "audio/ogg; codecs=opus", "formato_inconsistente", True),
    ],
)
async def test_formato_no_admitido_se_reconoce_y_deriva(
    almacen, cuenta, privado, datos, declarado, motivo, descarga
):
    almacen.ingresar([nota(mime=declarado)])
    canal = CanalMediosFake({"1001": MedioDescargado(datos, declarado)})
    stt = TranscriptorFake()
    assert await procesador(almacen, privado, canal=canal, transcriptor=stt).una_vez()
    assert (medio(almacen)["estado"], medio(almacen)["motivo"]) == ("RECHAZADO", motivo)
    assert bool(canal.llamadas) is descarga and not stt.llamadas
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    assert "formato no es compatible" in salientes(almacen)[0]


@pytest.mark.asyncio
async def test_no_se_sigue_ninguna_url_del_mensaje(almacen, cuenta, privado):
    almacen.ingresar(
        [nota(media_id="../../169.254.169.254", extra={"url": "http://169.254.169.254/latest", "link": "x"})]
    )
    canal = CanalMediosFake()
    assert await procesador(almacen, privado, canal=canal).una_vez() is False
    m = medio(almacen)
    assert (m["estado"], m["motivo"], m["media_id"]) == ("RECHAZADO", "media_id_invalido", "")
    assert not canal.llamadas
    with pytest.raises(MedioNoDisponible):
        await canal.descargar("111", "https://evil.example/audio.ogg", MAX_BYTES)


@pytest.mark.asyncio
async def test_adaptador_meta_solo_descarga_del_origen_de_medios_sin_redirecciones():
    pedidos = []

    def manejador(request: httpx.Request):
        pedidos.append(str(request.url))
        if request.url.host == "graph.facebook.com":
            destino = {
                "1": "https://evil.example/a.ogg",
                "2": "https://lookaside.fbsbx.com/redirige",
                "3": "https://lookaside.fbsbx.com/grande",
                "4": "https://lookaside.fbsbx.com/flujo",
                "5": "http://lookaside.fbsbx.com/plano",
            }[request.url.path.rsplit("/", 1)[1]]
            tamano = MAX_BYTES + 1 if destino.endswith("grande") else 10
            return httpx.Response(200, json={"url": destino, "mime_type": "audio/ogg", "file_size": tamano})
        if request.url.path == "/redirige":
            return httpx.Response(302, headers={"Location": "https://evil.example/"})
        if request.url.path == "/flujo":
            return httpx.Response(200, content=bytes(MAX_BYTES + 1))
        return httpx.Response(200, content=b"no-debe-llegar")

    http = httpx.AsyncClient(transport=httpx.MockTransport(manejador))
    canal = CanalMediosMeta("token-ficticio", "v21.0", http)
    for media_id, error in (("1", MedioNoDisponible), ("2", MedioNoDisponible), ("5", MedioNoDisponible)):
        with pytest.raises(error):
            await canal.descargar("111", media_id, MAX_BYTES)
    with pytest.raises(MedioExcedido):
        await canal.descargar("111", "3", MAX_BYTES)
    with pytest.raises(MedioExcedido):
        await canal.descargar("111", "4", MAX_BYTES)
    with pytest.raises(MedioNoDisponible):
        await canal.descargar("111", "http://x/y", MAX_BYTES)
    assert not any("evil.example" in p for p in pedidos)
    assert not any(p.startswith("http://") for p in pedidos)
    await http.aclose()
    with pytest.raises(Exception, match="no configurada"):
        CanalMediosMeta("", "v21.0", http)


@pytest.mark.asyncio
async def test_transcripcion_incierta_pide_aclaracion_sin_capturar(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    stt = TranscriptorFake(por_defecto=("me llamo ro... qui...", 0.31))
    assert await procesador(almacen, privado, ogg_opus(3), transcriptor=stt).una_vez()
    m = medio(almacen)
    assert (m["estado"], m["motivo"]) == ("ACLARACION", "transcripcion_incierta")
    assert m["transcripcion"] == "me llamo ro... qui..."  # se conserva para el operador
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    assert salientes(almacen) == [AUDIO_INCIERTO]
    assert atencion(almacen) == "AUTOMATICA"
    with almacen.conexion() as conn:
        assert not conn.execute("SELECT 1 FROM observacion").fetchone()


@pytest.mark.asyncio
async def test_baja_dictada_no_se_aplica_desde_una_transcripcion(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    stt = TranscriptorFake(por_defecto=("Quiero darme de baja", 0.97))
    assert await procesador(almacen, privado, ogg_opus(2), transcriptor=stt).una_vez()
    assert medio(almacen)["motivo"] == "baja_requiere_texto"
    assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    assert salientes(almacen) == [BAJA_POR_AUDIO]
    with almacen.conexion() as conn:
        assert not conn.execute("SELECT 1 FROM supresion").fetchone()


@pytest.mark.asyncio
@pytest.mark.parametrize("tipo", ["image", "document", "sticker", "video"])
async def test_otros_adjuntos_se_reconocen_y_derivan_sin_descargarse(almacen, cuenta, privado, tipo):
    almacen.ingresar([nota(tipo=tipo, mime="image/jpeg")])
    m = medio(almacen)
    assert (m["estado"], m["motivo"], m["tipo"]) == ("DERIVADO", "adjunto_no_procesable", tipo)
    canal = CanalMediosFake()
    assert await procesador(almacen, privado, canal=canal).una_vez() is False
    assert not canal.llamadas
    if tipo == "sticker":
        # Un sticker no pide respuesta (como una reacción): el bot no abre un turno ni pasa a una persona.
        assert not await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
        assert salientes(almacen) == [] and atencion(almacen) == "AUTOMATICA"
    else:
        assert await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
        # Imágenes, documentos y videos (comprobantes, por ejemplo) los revisa alguien del equipo.
        assert salientes(almacen) == [ADJUNTO_DERIVADO]
        assert atencion(almacen) == "PENDIENTE_HUMANO"


@pytest.mark.asyncio
async def test_toma_humana_durante_transcripcion_gana(almacen, cuenta, faq, privado):
    operador = Autenticacion(almacen).alta_operador(
        cuenta["ambito"], "rosa-audio", "solo-prueba-12345678", ["chat:read", "chat:assign"], [cuenta["id"]]
    )
    almacen.ingresar([nota()])

    def tomar():
        with almacen.conexion() as conn:
            c = conn.execute("SELECT * FROM conversacion").fetchone()
        return Atencion(almacen).comando(
            operador,
            c["id"],
            ComandoAtencion(action="TOMAR", expected_revision=c["revision"]),
            str(nuevo_id()),
        )

    async def durante():
        assert (await asyncio.to_thread(tomar)).state == "TOMADA"

    stt = TranscriptorFake(por_defecto=("¿Cuál es el horario?", 0.95), durante=durante)
    assert await procesador(almacen, privado, ogg_opus(3), transcriptor=stt).una_vez()
    m = medio(almacen)
    assert m["estado"] == "TRANSCRITO" and m["transcripcion"]  # disponible para el operador
    assert atencion(almacen) == "TOMADA"
    assert not await Turnos(almacen, Coordinador(almacen.settings)).una_vez()
    assert salientes(almacen) == []
    with almacen.conexion() as conn:
        assert not conn.execute("SELECT 1 FROM envio").fetchone()


@pytest.mark.asyncio
async def test_resultado_con_lease_vencido_no_se_publica(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    datos = ogg_opus(3)
    viejo_worker = procesador(almacen, privado, datos)
    viejo = viejo_worker.tomar()
    with almacen.conexion() as conn:
        conn.execute("UPDATE medio SET lease_until=now()-interval '1 second' WHERE id=%s", (viejo["id"],))
    nuevo_stt = TranscriptorFake(por_defecto=("texto vigente", 0.9))
    assert await procesador(almacen, privado, datos, transcriptor=nuevo_stt).una_vez()
    obsoleto = {"estado": "TRANSCRITO", "transcripcion": "texto obsoleto", "confianza": 0.99}
    assert not viejo_worker.completar(viejo, obsoleto)
    m = medio(almacen)
    assert m["transcripcion"] == "texto vigente" and m["intentos"] == 2


@pytest.mark.asyncio
async def test_fallo_temporal_reintenta_y_luego_deriva_sin_archivos_huerfanos(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    stt = TranscriptorFake(fallo=TimeoutError())
    worker = procesador(almacen, privado, ogg_opus(3), transcriptor=stt)
    for intento in range(1, 4):
        assert await worker.una_vez()
        m = medio(almacen)
        if intento < 3:
            assert (m["estado"], m["motivo"]) == ("PENDIENTE", "transcripcion_temporal")
            assert m["next_at"] > ahora()
            with almacen.conexion() as conn:
                conn.execute("UPDATE medio SET next_at=now(),revision=revision+1 WHERE id=%s", (m["id"],))
    assert (m["estado"], m["motivo"]) == ("DERIVADO", "reintentos_agotados")
    assert len(stt.llamadas) == 3 and not list(privado.raiz.iterdir())


@pytest.mark.asyncio
async def test_stt_deshabilitado_deriva_sin_descargar(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    canal = CanalMediosFake({"1001": MedioDescargado(ogg_opus(3))})
    worker = ProcesadorMedios(almacen, canal, transcriptor_configurado(almacen.settings), privado)
    assert await worker.una_vez()
    assert medio(almacen)["motivo"] == "transcripcion_no_disponible" and not canal.llamadas


class STTMedido(TranscriptorFake):
    nombre = "stt-medido-ficticio"
    requiere_presupuesto = True


@pytest.mark.asyncio
async def test_stt_con_costo_exige_presupuesto_y_lo_consume(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    stt = STTMedido(por_defecto=("¿Cuál es el horario?", 0.9))
    assert await procesador(almacen, privado, ogg_opus(30), transcriptor=stt).una_vez()
    assert medio(almacen)["motivo"] == "transcripcion_sin_presupuesto" and not stt.llamadas

    almacen.settings = almacen.settings.model_copy(update={"stt_precio_minuto": Decimal("0.006")})
    presupuestos = Presupuestos(almacen)
    presupuestos.configurar(
        cuenta["ambito"],
        "transcripcion",
        ahora() - timedelta(days=1),
        ahora() + timedelta(days=30),
        Decimal("0.0035"),
        "administrador-demo",
    )
    almacen.ingresar([nota("a2", "1002")])
    canal = CanalMediosFake({"1002": MedioDescargado(ogg_opus(30))})
    worker = ProcesadorMedios(almacen, canal, stt, privado, presupuestos)
    assert await worker.una_vez()
    m = medio(almacen)
    assert m["estado"] == "TRANSCRITO" and m["costo"] == Decimal("0.003")
    estado = presupuestos.estado(cuenta["ambito"])[0]
    assert estado["consumido"] == Decimal("0.003") and estado["alertas"] == [80]

    almacen.ingresar([nota("a3", "1003")])
    canal.medios["1003"] = MedioDescargado(ogg_opus(30))
    assert await worker.una_vez()
    assert medio(almacen)["motivo"] == "presupuesto_agotado"
    assert len(stt.llamadas) == 1
    assert presupuestos.estado(cuenta["ambito"])[0]["detenido"]


@pytest.mark.asyncio
async def test_caducidad_borra_bytes_y_transcripcion(almacen, cuenta, privado):
    almacen.ingresar([nota()])
    worker = procesador(almacen, privado, ogg_opus(3))
    assert await worker.una_vez()
    m = medio(almacen)
    assert (privado.raiz / m["clave_privada"]).exists()
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE medio SET expires_at=now()-interval '1 day',revision=revision+1 WHERE id=%s", (m["id"],)
        )
    assert worker.purgar_vencidos() == 1
    purgado = medio(almacen)
    assert purgado["clave_privada"] is None and purgado["transcripcion"] is None and purgado["eliminado_at"]
    assert not list(privado.raiz.iterdir())


def test_texto_y_audio_sin_medio_no_cambian_el_recorrido(almacen, cuenta, faq):
    almacen.ingresar([entrada()])
    assert Cola(almacen).tomar() is not None


# --- Configuración del STT real (sin red) --------------------------------------------------


def test_stt_real_queda_apagado_sin_configuracion(tmp_path):
    assert transcriptor_configurado(Settings(environment="test")) is None
    with pytest.raises(ValueError):
        Settings(environment="test", stt_mode="openai", media_dir=str(tmp_path))
    with pytest.raises(ValueError):
        Settings(environment="test", stt_api_key=SecretStr("sk-ficticia"))
    with pytest.raises(ValueError):
        Settings(
            environment="test",
            stt_mode="openai",
            media_dir=str(tmp_path),
            stt_api_key=SecretStr("sk-ficticia"),
            stt_model="whisper-1",
        )
    with pytest.raises(Exception, match="no configurada"):
        TranscriptorOpenAI(Settings(environment="test"))


@pytest.mark.asyncio
async def test_adaptador_stt_real_pide_espanol_y_confianza_con_cliente_falso(tmp_path):
    llamadas = []

    class Transcripciones:
        async def create(self, **kwargs):
            llamadas.append(kwargs)
            return type(
                "R",
                (),
                {
                    "text": " Hola ",
                    "language": "spanish",
                    "segments": [{"avg_logprob": -0.1, "start": 0, "end": 2, "no_speech_prob": 0.0}],
                },
            )()

    cliente = type("C", (), {"audio": type("A", (), {"transcriptions": Transcripciones()})()})()
    settings = Settings(
        environment="test",
        stt_mode="openai",
        media_dir=str(tmp_path),
        stt_api_key=SecretStr("sk-ficticia"),
        stt_model="whisper-1",
        stt_precio_minuto=Decimal("0.006"),
    )
    t = await TranscriptorOpenAI(settings, cliente).transcribir(b"audio", "ogg_opus")
    assert t.texto == "Hola" and t.confianza == pytest.approx(0.9048, abs=1e-3)
    assert llamadas[0]["language"] == "es" and llamadas[0]["response_format"] == "verbose_json"
    assert llamadas[0]["file"][0] == "nota.ogg"
    assert confianza_segmentos([]) is None
    assert confianza_segmentos([{"avg_logprob": -0.1}]) is None


@pytest.mark.asyncio
async def test_adaptador_meta_descarga_con_el_token_del_numero_o_el_global():
    autorizaciones = []

    def manejador(request: httpx.Request):
        autorizaciones.append(request.headers["authorization"])
        if request.url.host == "graph.facebook.com":
            return httpx.Response(
                200, json={"url": "https://lookaside.fbsbx.com/a", "mime_type": "audio/ogg", "file_size": 3}
            )
        return httpx.Response(200, content=b"ogg")

    http = httpx.AsyncClient(transport=httpx.MockTransport(manejador))
    canal = CanalMediosMeta("token-global", "v21.0", http)
    await canal.descargar("111", "7", MAX_BYTES)
    await canal.descargar("222", "8", MAX_BYTES, "token-de-kelin")
    assert autorizaciones == ["Bearer token-global"] * 2 + ["Bearer token-de-kelin"] * 2
    await http.aclose()
