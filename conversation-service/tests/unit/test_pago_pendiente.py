"""Sin pago no hay entrada (specs/018, R0).

El bot explica cómo seguir: no muestra un error ni un QR que no existe.
"""

from types import SimpleNamespace

from renaser_conversacion.dominio.operaciones import (
    ENTRADA_PAGO_PENDIENTE,
    INSCRITO_PAGO_PENDIENTE,
    HerramientasNegocio,
)


def _resultado(estado, reason=None):
    return SimpleNamespace(estado=estado, reason=reason)


def _solicitud(tipo):
    return SimpleNamespace(operation=SimpleNamespace(type=tipo))


def test_inscrito_sin_pago_recibe_el_aviso_de_pago_y_no_el_de_la_entrada():
    texto = HerramientasNegocio._texto_resultado(
        _solicitud("INSCRIBIR"), _resultado("APLICADA", "pago_pendiente")
    )

    assert texto == INSCRITO_PAGO_PENDIENTE
    assert "botón" not in texto


def test_pedir_la_entrada_sin_pago_explica_que_falta_el_pago():
    for tipo in ("CONFIRMAR_PARTICIPACION", "REENVIAR_QR"):
        texto = HerramientasNegocio._texto_resultado(
            _solicitud(tipo), _resultado("RECHAZADA", "pago_pendiente")
        )
        assert texto == ENTRADA_PAGO_PENDIENTE


def test_los_demas_resultados_no_cambian():
    assert HerramientasNegocio._texto_resultado(_solicitud("INSCRIBIR"), _resultado("APLICADA")).startswith(
        "Tu inscripción quedó registrada. Pulsa un botón"
    )
    otra = HerramientasNegocio._texto_resultado(_solicitud("REENVIAR_QR"), _resultado("RECHAZADA", "otra"))
    assert otra == "No se aplicó la solicitud. El equipo revisará el caso."
