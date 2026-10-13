from decimal import Decimal

from renaser_conversacion.dominio.presupuesto import Presupuestos


def test_asegurar_mes_crea_el_presupuesto_una_sola_vez(almacen, cuenta):
    presupuestos = Presupuestos(almacen)
    assert presupuestos.asegurar_mes(Decimal("10")) == 1
    # Repetirlo (cada minuto en el worker) no crea otro ni reinicia el gasto.
    assert presupuestos.asegurar_mes(Decimal("10")) == 0
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT limite_costo, configurado_por FROM presupuesto").fetchone()
    assert fila["limite_costo"] == Decimal("10") and fila["configurado_por"] == "worker:mensual"
