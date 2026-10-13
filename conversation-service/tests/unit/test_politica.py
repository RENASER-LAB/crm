from datetime import timedelta

import pytest

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.dominio.politica import rechazar


@pytest.mark.parametrize(
    ("cambio", "motivo"),
    [
        ({"fase": "SOMBRA"}, "otro_dueno"),
        ({"bot_pausado": True}, "cuenta_pausada"),
        ({"suprimido": True}, "baja"),
        ({"expected_revision": 0}, "revision_obsoleta"),
        ({"valid_until": ahora() - timedelta(seconds=1)}, "solicitud_caducada"),
        ({"atencion": "TOMADA"}, "atencion_humana"),
        ({"ultima_entrada": ahora() - timedelta(hours=25)}, "ventana_cerrada"),
        ({"envios_hora": 30}, "tope"),
        ({"origen": "CAMPANA"}, "finalidad_no_autorizada"),
    ],
)
def test_gate(cambio, motivo):
    t = ahora()
    contexto = {
        "fase": "NUEVO",
        "bot_pausado": False,
        "suprimido": False,
        "revision": 1,
        "expected_revision": 1,
        "valid_until": t + timedelta(minutes=5),
        "atencion": "AUTOMATICA",
        "derivacion": False,
        "ultima_entrada": t,
        "envios_hora": 0,
        "limite": 30,
        "origen": "RESPUESTA",
        "ambito": "demo",
        "cuenta_id": "cuenta-demo",
        "interlocutor": "51999999001",
        "contenido": {"type": "text", "body": "Hola"},
        "autorizacion_ref": {"id": "aut-demo", "revision": 1},
        "autorizacion_local": {
            "id": "aut-demo",
            "revision": 1,
            "ambito": "demo",
            "cuenta_id": "cuenta-demo",
            "interlocutor": "51999999001",
            "estado": "VIGENTE",
            "finalidad": "SERVICIO",
            "evidencia": {"texto": "consulta"},
            "valid_until": t + timedelta(hours=1),
        },
    }
    assert rechazar(contexto, t) is None
    assert rechazar(contexto | cambio, t) == motivo


def contexto_finalidad(finalidad="TRAMITE", origen="AGENDA"):
    t = ahora()
    return {
        "fase": "NUEVO",
        "bot_pausado": False,
        "suprimido": False,
        "revision": 1,
        "expected_revision": 1,
        "valid_until": t + timedelta(minutes=5),
        "atencion": "AUTOMATICA",
        "derivacion": False,
        "ultima_entrada": t - timedelta(days=2),
        "envios_hora": 0,
        "limite": 30,
        "origen": origen,
        "ambito": "demo",
        "cuenta_id": "cuenta-demo",
        "interlocutor": "51999999001",
        "contenido": {
            "type": "template",
            "name": "recordatorio_demo",
            "language": "es",
            "variables": {"1": "Rosa"},
        },
        "autorizacion_ref": {"id": "aut-demo", "revision": 1},
        "autorizacion_local": {
            "id": "aut-demo",
            "revision": 1,
            "ambito": "demo",
            "cuenta_id": "cuenta-demo",
            "interlocutor": "51999999001",
            "estado": "VIGENTE",
            "finalidad": finalidad,
            "evidencia": {"texto": "Acepto", "version": "v1", "origen": "WHATSAPP"},
            "valid_until": t + timedelta(days=1),
        },
        "plantilla_local": {
            "estado": "APROBADA",
            "finalidad": finalidad,
            "variables": ["1"],
            "valid_until": t + timedelta(days=1),
        },
    }


@pytest.mark.parametrize(
    ("cambio", "motivo"),
    [
        ({"autorizacion_local": None}, "sin_autorizacion"),
        ({"plantilla_local": None}, "plantilla_no_aprobada"),
        ({"contenido": {"type": "text", "body": "recordatorio"}}, "ventana_cerrada"),
        ({"suprimido": True}, "baja"),
        ({"origen": "CAMPANA"}, "finalidad_no_autorizada"),
    ],
)
def test_agenda_fuera_ventana_solo_con_consentimiento_y_plantilla(cambio, motivo):
    context = contexto_finalidad()
    assert rechazar(context, ahora()) is None
    assert rechazar(context | cambio, ahora()) == motivo


@pytest.mark.parametrize(
    ("campo", "valor", "motivo"),
    [
        ("revision", 2, "autorizacion_obsoleta"),
        ("cuenta_id", "otra", "autorizacion_ajena"),
        ("interlocutor", "51999999002", "autorizacion_ajena"),
        ("ambito", "otro", "autorizacion_ajena"),
        ("estado", "REVOCADA", "autorizacion_revocada"),
        ("valid_until", ahora() - timedelta(seconds=1), "autorizacion_caducada"),
        ("evidencia", {}, "sin_evidencia"),
    ],
)
def test_autorizacion_versionada_ajena_o_caducada_no_da_permiso(campo, valor, motivo):
    context = contexto_finalidad()
    context["autorizacion_local"][campo] = valor
    assert rechazar(context, ahora()) == motivo


def test_pausa_bot_no_cancela_agenda_y_variables_deben_coincidir():
    context = contexto_finalidad() | {"bot_pausado": True}
    assert rechazar(context, ahora()) is None
    context["contenido"]["variables"] = {"2": "Rosa"}
    assert rechazar(context, ahora()) == "variables_plantilla_invalidas"


def test_manual_solo_por_operador_que_tiene_conversacion():
    context = contexto_finalidad("SERVICIO", "MANUAL")
    context.update(
        atencion="TOMADA",
        operador_id=nuevo_id(),
        operador_envio=nuevo_id(),
        ultima_entrada=ahora(),
        contenido={"type": "text", "body": "Hola"},
    )
    assert rechazar(context, ahora()) == "operador_no_responsable"
    context["operador_envio"] = context["operador_id"]
    assert rechazar(context, ahora()) is None


@pytest.mark.parametrize("origen", ["RESPUESTA", "MANUAL", "AGENDA", "INSCRIPCION", "CAMPANA"])
def test_baja_prevalece_para_todos_los_origenes(origen):
    context = contexto_finalidad() | {"origen": origen, "suprimido": True}
    assert rechazar(context, ahora()) == "baja"


def test_campana_autorizada_exige_plantilla_incluso_dentro_de_ventana():
    context = contexto_finalidad("CAMPANA", "CAMPANA") | {"ultima_entrada": ahora()}
    assert rechazar(context, ahora()) is None
    context["contenido"] = {"type": "text", "body": "Invitación"}
    assert rechazar(context, ahora()) == "campana_requiere_plantilla"
