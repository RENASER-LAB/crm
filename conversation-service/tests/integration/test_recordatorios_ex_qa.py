"""QA (sin commitear): concurrencia de POST /v1/ex/recordatorios con el mismo recordatorioId."""

import threading

from postulantes_util import recordatorio
from test_recordatorios_ex import plantilla, uno

from renaser_conversacion.dominio.contrato_ex import RecordatorioEX
from renaser_conversacion.dominio.modelos import ErrorDominio, nuevo_id
from renaser_conversacion.dominio.recordatorios_ex import RecordatoriosEX


def _a_la_vez(almacen, cuerpos):
    barrera = threading.Barrier(len(cuerpos))
    resultados = [None] * len(cuerpos)

    def uno_(i, cuerpo):
        barrera.wait()
        try:
            resultados[i] = ("ok", RecordatoriosEX(almacen).recordar(RecordatorioEX.model_validate(cuerpo)))
        except ErrorDominio as e:
            resultados[i] = (e.code, e.status)

    hilos = [threading.Thread(target=uno_, args=(i, c)) for i, c in enumerate(cuerpos)]
    for h in hilos:
        h.start()
    for h in hilos:
        h.join()
    return resultados


def test_mismo_id_mismo_contenido_a_la_vez_un_solo_envio(almacen, cuenta):
    plantilla(almacen, cuenta)
    cuerpo = recordatorio(recordatorio_id=nuevo_id())
    res = _a_la_vez(almacen, [cuerpo] * 4)
    assert all(r[0] == "ok" for r in res), res
    assert uno(almacen, "SELECT count(*) AS n FROM envio")["n"] == 1
    assert uno(almacen, "SELECT count(*) AS n FROM autorizacion_envio")["n"] == 1


def test_mismo_id_otro_telefono_a_la_vez_un_solo_envio(almacen, cuenta):
    plantilla(almacen, cuenta)
    rid = nuevo_id()
    a = recordatorio(recordatorio_id=rid)
    b = recordatorio(recordatorio_id=rid, telefono="+51911111111")
    res = _a_la_vez(almacen, [a, b])
    assert sorted(r[0] for r in res) == ["RECORDATORIO_DISTINTO", "ok"], res
    assert uno(almacen, "SELECT count(*) AS n FROM envio")["n"] == 1
    assert uno(almacen, "SELECT count(*) AS n FROM recordatorio_ex")["n"] == 1
