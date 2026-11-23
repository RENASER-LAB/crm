"""Las plantillas aprobadas en Meta llegan a `plantilla_autorizada` (base de ensayo)."""

from pydantic import SecretStr

from renaser_conversacion.workers.plantillas import PlantillasMeta


class RegistroDeEnsayo:
    def __init__(self, plantillas):
        self.plantillas, self.pedidos = plantillas, []

    def plantillas_de_la_waba(self, waba_id, token):
        self.pedidos.append((waba_id, token))
        return self.plantillas


def graph(nombre, status="APPROVED", cuerpo="Hola {{1}}, es el {{2}}.", category="UTILITY"):
    return {
        "name": nombre,
        "language": "es",
        "status": status,
        "category": category,
        "components": [{"type": "BODY", "text": cuerpo}],
    }


def principal(almacen, cuenta):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE cuenta_canal SET principal=true,estado='ACTIVO',revision=revision+1 WHERE id=%s",
            (cuenta["id"],),
        )


def ajustes(almacen):
    return almacen.settings.model_copy(
        update={"meta_waba_id": "1895731004722615", "meta_token": SecretStr("tok")}
    )


def filas(almacen):
    with almacen.conexion() as conn:
        return {
            r["nombre"]: r
            for r in conn.execute("SELECT nombre,estado,finalidad,variables,fuente FROM plantilla_autorizada")
        }


def test_el_principal_copia_sus_plantillas_de_la_waba_del_crm(almacen, cuenta):
    principal(almacen, cuenta)
    registro = RegistroDeEnsayo(
        [graph("entrada_evento"), graph("encuesta", "PENDING"), graph("rara", "OTRO")]
    )
    resumen = PlantillasMeta(almacen, ajustes(almacen), registro).sincronizar()
    assert registro.pedidos == [("1895731004722615", "tok")]
    assert resumen == {str(cuenta["id"]): 2}
    guardadas = filas(almacen)
    assert set(guardadas) == {"entrada_evento", "encuesta"}
    assert guardadas["entrada_evento"]["estado"] == "APROBADA"
    assert guardadas["entrada_evento"]["finalidad"] == "TRAMITE"
    assert guardadas["entrada_evento"]["variables"] == ["1", "2"]
    assert guardadas["encuesta"]["estado"] == "EN_REVISION"


def test_marketing_entra_como_campana_y_releer_no_la_cambia(almacen, cuenta):
    principal(almacen, cuenta)
    registro = RegistroDeEnsayo([graph("invitacion", category="MARKETING"), graph("entrada_evento")])
    PlantillasMeta(almacen, ajustes(almacen), registro).sincronizar()
    guardadas = filas(almacen)
    assert guardadas["invitacion"]["finalidad"] == "CAMPANA"
    assert guardadas["entrada_evento"]["finalidad"] == "TRAMITE"
    # Si Meta la reclasifica después, la finalidad ya fijada en el bot no se toca.
    PlantillasMeta(
        almacen,
        ajustes(almacen),
        RegistroDeEnsayo([graph("invitacion"), graph("entrada_evento", category="MARKETING")]),
    ).sincronizar()
    releidas = filas(almacen)
    assert releidas["invitacion"]["finalidad"] == "CAMPANA"
    assert releidas["entrada_evento"]["finalidad"] == "TRAMITE"


def test_releer_actualiza_estado_y_variables_sin_tocar_la_finalidad(almacen, cuenta):
    principal(almacen, cuenta)
    PlantillasMeta(almacen, ajustes(almacen), RegistroDeEnsayo([graph("entrada_evento")])).sincronizar()
    with almacen.conexion() as conn:
        conn.execute("UPDATE plantilla_autorizada SET finalidad='SERVICIO',revision=revision+1")
    nueva = graph("entrada_evento", "PAUSED", cuerpo="{{1}} {{2}} {{3}}")
    PlantillasMeta(almacen, ajustes(almacen), RegistroDeEnsayo([nueva])).sincronizar()
    fila = filas(almacen)["entrada_evento"]
    assert (fila["estado"], fila["finalidad"], fila["variables"]) == ("PAUSADA", "SERVICIO", ["1", "2", "3"])


def test_sin_waba_no_pregunta_a_meta(almacen, cuenta):
    principal(almacen, cuenta)
    registro = RegistroDeEnsayo([graph("entrada_evento")])
    sin_waba = almacen.settings.model_copy(update={"meta_waba_id": "", "meta_token": SecretStr("tok")})
    assert PlantillasMeta(almacen, sin_waba, registro).sincronizar() == {
        str(cuenta["id"]): "sin_waba_o_token"
    }
    assert registro.pedidos == []
    assert filas(almacen) == {}
