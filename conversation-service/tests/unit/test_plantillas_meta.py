"""Traducción de una plantilla de Graph a una fila de `plantilla_autorizada` (sin base de datos)."""

from renaser_conversacion.workers.plantillas import PlantillasMeta, fila_de_meta


def graph(status="APPROVED", cuerpo="Hola {{1}}, te esperamos en {{2}}.", **extra):
    return {
        "name": "recordatorio_evento",
        "language": "es",
        "status": status,
        "category": "UTILITY",
        "components": [{"type": "HEADER", "format": "IMAGE"}, {"type": "BODY", "text": cuerpo}],
        **extra,
    }


def test_aprobada_con_sus_variables_en_orden():
    assert fila_de_meta(graph(cuerpo="{{2}} y {{1}}, luego {{10}} y otra vez {{1}}")) == (
        "recordatorio_evento",
        "es",
        "APROBADA",
        ["1", "2", "10"],
        "TRAMITE",
    )


def test_marketing_entra_como_campana_y_lo_demas_como_tramite():
    assert fila_de_meta(graph(category="MARKETING"))[4] == "CAMPANA"
    assert fila_de_meta(graph(category="marketing"))[4] == "CAMPANA"
    assert fila_de_meta(graph(category="UTILITY"))[4] == "TRAMITE"
    assert fila_de_meta(graph(category="AUTHENTICATION"))[4] == "TRAMITE"
    sin_categoria = graph()
    del sin_categoria["category"]
    assert fila_de_meta(sin_categoria)[4] == "TRAMITE"


def test_estados_de_meta():
    assert fila_de_meta(graph("PENDING"))[2] == "EN_REVISION"
    assert fila_de_meta(graph("REJECTED"))[2] == "RECHAZADA"
    assert fila_de_meta(graph("PAUSED"))[2] == "PAUSADA"
    assert fila_de_meta(graph("DISABLED"))[2] == "RETIRADA"


def test_sin_variables_y_sin_cuerpo():
    assert fila_de_meta(graph(cuerpo="Sin datos"))[3] == []
    assert fila_de_meta({**graph(), "components": []})[3] == []


def test_lo_que_no_se_puede_usar_se_descarta():
    assert fila_de_meta(graph("ALGO_NUEVO")) is None
    assert fila_de_meta({**graph(), "name": None}) is None
    assert fila_de_meta({**graph(), "language": ""}) is None


def test_solo_sincroniza_al_arrancar_y_cada_seis_horas():
    llamadas = []

    class Contador(PlantillasMeta):
        def sincronizar(self):
            llamadas.append(1)
            return {}

    reloj = iter([0, 60, 6 * 3600 - 1, 6 * 3600 + 1])
    tarea = Contador(None, None, None, reloj=lambda: next(reloj))
    for _ in range(4):
        tarea.una_vez()
    assert len(llamadas) == 2


def test_un_error_no_tumba_el_worker():
    class Rota(PlantillasMeta):
        def sincronizar(self):
            raise RuntimeError("Meta caída")

    assert Rota(None, None, None, reloj=lambda: 0).una_vez() is False
