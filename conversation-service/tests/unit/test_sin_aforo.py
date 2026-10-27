"""Cupos llenos (specs/023): el bot arma el mensaje con datos del CRM, con cariño y sin culpar a nadie."""

from types import SimpleNamespace

from renaser_conversacion.dominio.contratos import CobroCRM, ResultadoOperacion
from renaser_conversacion.dominio.operaciones import (
    HerramientasNegocio,
    texto_sin_aforo,
    texto_sin_aforo_de,
)


def test_el_mensaje_es_solidario_y_ofrece_la_lista_de_espera():
    texto = texto_sin_aforo("Carla Pérez", "Taller Arequipa")

    assert texto.startswith("Lo sentimos mucho, Carla, los cupos de Taller Arequipa se acaban de llenar 😔.")
    assert "en la lista de espera: si se libera un lugar, te aviso por aquí." in texto
    assert texto.endswith("Gracias por tu interés en RENASER 🙌.")
    # No culpa a nadie.
    assert "otra persona" not in texto and "agarró" not in texto


def test_quien_ya_habia_reservado_queda_primero_en_la_lista():
    assert "Te dejamos primero en la lista de espera" in texto_sin_aforo("Ana", "Taller", primera=True)


def test_menciona_las_ofertas_parecidas_que_si_tienen_lugar():
    texto = texto_sin_aforo("Ana", "Taller sábado", ["Taller domingo", "Taller online"])

    assert "todavía hay lugar en: Taller domingo, Taller online." in texto


def test_sin_nombre_ni_campana_no_inventa_nada():
    texto = texto_sin_aforo()

    assert texto.startswith("Lo sentimos mucho, los cupos se acaban de llenar")


def test_el_cobro_sin_cupo_trae_los_datos_del_mensaje():
    cobro = CobroCRM.model_validate(
        {
            "estado": "SIN_CUPO",
            "nombre": "Ana Ruiz",
            "campana": "Taller",
            "alternativas": ["Otro"],
            "primera": True,
        }
    )

    assert "Lo sentimos mucho, Ana, los cupos de Taller" in texto_sin_aforo_de(cobro)
    assert "primero en la lista" in texto_sin_aforo_de(cobro)


def test_inscribirse_sin_aforo_responde_con_el_mensaje_y_no_con_el_de_pago_pendiente():
    resultado = SimpleNamespace(
        estado="APLICADA",
        reason="sin_aforo",
        instruccion_pago=None,
        sin_aforo=SimpleNamespace(nombre="Luz Mena", campana="Taller gratis", alternativas=[], primera=False),
    )
    solicitud = SimpleNamespace(operation=SimpleNamespace(type="INSCRIBIR"))

    texto = HerramientasNegocio._texto_resultado(solicitud, resultado)

    assert texto.startswith("Lo sentimos mucho, Luz, los cupos de Taller gratis")


def test_el_contrato_acepta_el_resultado_con_sin_aforo():
    assert "sin_aforo" in ResultadoOperacion.model_fields
