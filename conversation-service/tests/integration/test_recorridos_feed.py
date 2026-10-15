"""T009: las versiones de recorrido que llegan por el feed quedan guardadas, inmutables y con una vigente."""

from datetime import timedelta
from uuid import uuid4

import pytest
from recorridos_util import con_texto, gratuita

from renaser_conversacion.dominio.modelos import ahora, digest
from renaser_conversacion.dominio.publicaciones import Publicaciones
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.workers.conocimiento import ConocimientoCRM

CAMPANA = uuid4()


def item(revision, definicion, *, version=None, campana=CAMPANA, retired=False, huella=None, **hechos):
    facts = (
        {}
        if retired
        else {
            "campana_id": str(campana),
            "codigo": "abcd2345",
            "tipo": definicion["tipo"],
            "version": version or revision,
            "huella": huella or digest(definicion),
            "definicion": definicion,
            **hechos,
        }
    )
    return {
        "source": "crm:recorrido",
        "external_entity": f"recorrido:{campana}",
        "revision": revision,
        "published_at": (ahora() - timedelta(minutes=1)).isoformat(),
        "valid_until": None,
        "retired": retired,
        "approved_by": "crm:publicacion",
        "content": {
            "type": "RECORRIDO",
            "palabras": [],
            "respuesta": "Retirado" if retired else "Recorrido de la campaña",
            "facts": facts,
        },
    }


@pytest.fixture
def ingresar(almacen, cuenta):
    principal = Autenticacion(almacen).servicio(
        Autenticacion(almacen).alta_servicio(cuenta["ambito"], ["knowledge:publish"], [cuenta["id"]])
    )
    publicaciones = Publicaciones(almacen)

    def _ingresar(it):
        sobre = ConocimientoCRM.sobre(cuenta["ambito"], it)
        return publicaciones.ingresar(principal, sobre, str(sobre.event_id))

    return _ingresar


def versiones(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT version,vigente,huella,definicion FROM recorrido_version ORDER BY version"
        ).fetchall()


def test_la_primera_version_queda_guardada_y_vigente(almacen, ingresar):
    resultado = ingresar(item(1, gratuita()))
    assert resultado.estado == "APLICADO"
    [v] = versiones(almacen)
    assert (v["version"], v["vigente"], v["huella"]) == (1, True, digest(gratuita()))
    assert v["definicion"]["inicio"] == "bienvenida"


def test_repetir_la_misma_publicacion_no_duplica(almacen, ingresar):
    primera = item(1, gratuita())
    ingresar(primera)
    assert ingresar(primera).estado == "APLICADO"
    assert len(versiones(almacen)) == 1


def test_una_version_nueva_pasa_a_ser_la_vigente_sin_borrar_la_anterior(almacen, ingresar):
    ingresar(item(1, gratuita()))
    ingresar(item(2, con_texto(gratuita(), "bienvenida", "Hola de nuevo")))
    assert [(v["version"], v["vigente"]) for v in versiones(almacen)] == [(1, False), (2, True)]


def test_volver_a_una_version_anterior_reemite_su_numero_en_una_revision_nueva(almacen, ingresar):
    ingresar(item(1, gratuita()))
    ingresar(item(2, con_texto(gratuita(), "bienvenida", "Hola de nuevo")))
    resultado = ingresar(item(3, gratuita(), version=1))  # el CRM volvió a la v1
    assert resultado.estado == "APLICADO"
    assert [(v["version"], v["vigente"]) for v in versiones(almacen)] == [(1, True), (2, False)]


def test_la_misma_version_con_otra_huella_es_conflicto_y_no_cambia_nada(almacen, ingresar):
    ingresar(item(1, gratuita()))
    otra = con_texto(gratuita(), "bienvenida", "Texto distinto")
    resultado = ingresar(item(2, otra, version=1))
    assert (resultado.estado, resultado.reason) == ("CONFLICTO", "version_distinta")
    [v] = versiones(almacen)
    assert v["definicion"]["pasos"][0]["mensaje"]["texto"] != "Texto distinto"


def test_retirar_deja_a_la_campana_sin_version_vigente_pero_conserva_las_versiones(almacen, ingresar):
    ingresar(item(1, gratuita()))
    ingresar(item(2, gratuita(), retired=True))
    assert [(v["version"], v["vigente"]) for v in versiones(almacen)] == [(1, False)]


def test_una_publicacion_vieja_no_revive_una_retirada(almacen, ingresar):
    ingresar(item(1, gratuita()))
    ingresar(item(2, gratuita(), retired=True))
    resultado = ingresar(item(1, gratuita()))
    assert resultado.estado == "RECHAZADO"
    assert versiones(almacen)[0]["vigente"] is False


def test_un_recorrido_fuera_de_contrato_se_rechaza_sin_guardar_nada(almacen, ingresar):
    from renaser_conversacion.dominio.modelos import ErrorDominio

    roto = gratuita()
    roto["pasos"][0]["opciones"][1]["accion"]["paso"] = "no_existe"
    with pytest.raises(ErrorDominio) as error:
        ingresar(item(1, roto))
    assert error.value.code == "publicacion_invalida"
    with pytest.raises(ErrorDominio):  # campaña de los hechos distinta de la de la entidad
        ingresar(item(1, gratuita(), campana=uuid4()) | {"external_entity": f"recorrido:{CAMPANA}"})
    assert versiones(almacen) == []


def test_las_publicaciones_de_recorrido_no_llegan_al_contexto_del_modelo(almacen, cuenta, ingresar):
    from renaser_conversacion.agentes.coordinador import para_el_modelo

    ingresar(item(1, gratuita()))
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT id,contenido FROM publicacion").fetchone()
    contexto = para_el_modelo({"historial": [], "entradas": [], "publicaciones": [fila]})
    assert contexto["publicaciones"] == []
