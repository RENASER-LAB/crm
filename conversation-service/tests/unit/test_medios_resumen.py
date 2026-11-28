"""G6 (spec 044, FR-25, A-02): sin transcripción real, el audio de un pedido de resumen pide el texto."""

from renaser_conversacion.infraestructura.medios import (
    AUDIO_NO_PROCESABLE,
    AUDIO_POR_ESCRITO,
    enriquecer_mensajes,
    propuesta_por_medios,
)

SIN_STT = {"tipo": "audio", "estado": "DERIVADO", "motivo": "transcripcion_no_disponible"}


def entradas(medio):
    return [{"id": "m1", "tipo": "audio", "texto": "", "medio": medio}]


def test_con_pedido_de_resumen_y_transcripcion_apagada_pide_el_texto_y_no_deriva():
    p = propuesta_por_medios(entradas(SIN_STT), pedido_resumen=True)
    assert p.respuesta in AUDIO_POR_ESCRITO and "por escrito" in p.respuesta
    assert p.derivar is False and p.motivo == "resumen:audio_por_escrito"


def test_sin_pedido_el_comportamiento_de_hoy_no_cambia():
    p = propuesta_por_medios(entradas(SIN_STT))
    assert p.respuesta == AUDIO_NO_PROCESABLE.format(detalle="") and p.derivar is True
    assert propuesta_por_medios(entradas(SIN_STT), pedido_resumen=False) == p


def test_con_pedido_pero_otro_motivo_de_fallo_sigue_como_hoy():
    largo = {"tipo": "audio", "estado": "RECHAZADO", "motivo": "audio_excede_60_s"}
    p = propuesta_por_medios(entradas(largo), pedido_resumen=True)
    assert p.derivar is True and "60 segundos" in p.respuesta


def test_con_pedido_una_imagen_se_deriva_como_hoy():
    imagen = {"tipo": "image", "estado": "DERIVADO", "motivo": "tipo_no_soportado"}
    assert propuesta_por_medios(entradas(imagen), pedido_resumen=True).derivar is True


def test_una_persona_recibe_siempre_la_misma_redaccion_y_hay_de_2_a_3():
    assert 2 <= len(AUDIO_POR_ESCRITO) <= 3
    una = propuesta_por_medios(entradas(SIN_STT), pedido_resumen=True, semilla="51999999001").respuesta
    assert (
        una == propuesta_por_medios(entradas(SIN_STT), pedido_resumen=True, semilla="51999999001").respuesta
    )


def test_con_transcriptor_falso_el_texto_sustituye_al_audio_y_no_hay_nada_que_pedir():
    mensajes = [{"id": "m1", "direccion": "ENTRANTE", "tipo": "audio", "texto": ""}]

    class Conn:
        def execute(self, *_a, **_k):
            class R:
                @staticmethod
                def fetchall():
                    return [
                        {
                            "mensaje_id": "m1",
                            "tipo": "audio",
                            "estado": "TRANSCRITO",
                            "motivo": None,
                            "transcripcion": "me ayudó a ordenar mis ventas",
                        }
                    ]

            return R

    [m] = enriquecer_mensajes(Conn(), mensajes)
    assert (m["texto"], m["tipo"]) == ("me ayudó a ordenar mis ventas", "text")
    assert propuesta_por_medios([m], pedido_resumen=True) is None
