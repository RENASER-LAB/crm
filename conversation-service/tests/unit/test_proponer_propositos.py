"""El script de apoyo que propone EVENTO cuando todas las reglas de una cuenta comparten campaña (spec
016)."""

import importlib.util
import sys
from pathlib import Path

sys.dont_write_bytecode = True  # el script vive fuera del paquete: que no deje __pycache__ en scripts/

RAIZ = Path(__file__).resolve().parents[3]
spec = importlib.util.spec_from_file_location(
    "proponer_propositos", RAIZ / "scripts" / "proponer_propositos.py"
)
pp = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pp)

CUENTAS = [
    {"id": "a", "usuario": "escuela_renaser", "red": "INSTAGRAM"},
    {"id": "b", "usuario": "renaser.consulting", "red": "INSTAGRAM"},
    {"id": "c", "usuario": "paraisoderenaser", "red": "FACEBOOK"},
    {"id": "t", "usuario": "tiktok", "red": "TIKTOK"},
    {"id": "d", "usuario": "kelin.merma", "red": "INSTAGRAM", "proposito": {"tipo": "HUMANO"}},
]


def regla(cuenta, campana, activa=True, modo=None):
    return {"cuentaId": cuenta, "campanaId": campana, "activa": activa, "campanaModo": modo}


def por_usuario(filas):
    return {f["usuario"]: f for f in filas}


def test_propone_evento_si_todas_las_reglas_activas_comparten_campana():
    filas = por_usuario(
        pp.proponer(CUENTAS, [regla("a", "k1"), regla("a", "k1"), regla("a", "k2", activa=False)])
    )
    assert (filas["escuela_renaser"]["propuesta"], filas["escuela_renaser"]["campana"]) == ("EVENTO", "k1")


def test_no_propone_si_hay_varias_campanas_o_ninguna_y_dice_por_que():
    filas = por_usuario(pp.proponer(CUENTAS, [regla("c", "k1"), regla("c", "k2")]))
    assert (
        filas["paraisoderenaser"]["propuesta"] == "NINGUNO"
        and "2 campañas" in filas["paraisoderenaser"]["motivo"]
    )
    assert (
        filas["renaser.consulting"]["propuesta"] == "NINGUNO"
        and "No tiene reglas" in filas["renaser.consulting"]["motivo"]
    )


def test_una_regla_para_todas_cuenta_para_cada_cuenta_y_la_de_la_cuenta_no_propone_campana():
    filas = por_usuario(pp.proponer(CUENTAS, [regla(None, "k9")]))
    assert filas["escuela_renaser"]["campana"] == "k9" and filas["paraisoderenaser"]["campana"] == "k9"
    filas = por_usuario(pp.proponer(CUENTAS, [regla(None, None, modo="CUENTA")]))
    assert all(f["propuesta"] == "NINGUNO" for f in filas.values())


def test_no_toca_lo_que_ya_se_eligio_ni_a_tiktok():
    filas = por_usuario(pp.proponer(CUENTAS, [regla("d", "k1")]))
    assert filas["kelin.merma"]["propuesta"] == "NINGUNO" and "Ya tiene" in filas["kelin.merma"]["motivo"]
    assert "tiktok" not in filas
