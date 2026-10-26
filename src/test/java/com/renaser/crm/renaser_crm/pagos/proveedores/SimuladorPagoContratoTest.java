package com.renaser.crm.renaser_crm.pagos.proveedores;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.AvisoCrudo;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.CobroCreado;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;

import tools.jackson.databind.json.JsonMapper;

/** El simulador cumple el mismo contrato que cumplirá la pasarela real. */
class SimuladorPagoContratoTest extends ContratoProveedorPagoTest {

    private final MockEnvironment entorno = new MockEnvironment().withProperty("SIMULADOR_SECRETO", "secreto-de-prueba");
    private final SimuladorPago simulador = new SimuladorPago(new ResolutorSecretos(entorno), JsonMapper.builder().build(),
            ZoneId.of("America/Lima"), entorno);
    private final CuentaCobro cuenta = CuentaCobro.nueva(SimuladorPago.CODIGO, "Simulada", "SIMULADOR_SECRETO", null,
            AHORA);

    @Override
    protected ProveedorPago proveedor() {
        return simulador;
    }

    @Override
    protected CuentaCobro cuenta() {
        return cuenta;
    }

    @Override
    protected AvisoCrudo avisoDePago(CobroCreado cobro, CodigoOrden codigo, Dinero importe) {
        return simulador.simularPago(cobro.referencia(), codigo.valor(), importe, "YAPE", cuenta, AHORA);
    }

    @Override
    protected void pagarSinAviso(CobroCreado cobro, CodigoOrden codigo, Dinero importe) {
        simulador.simularPago(cobro.referencia(), codigo.valor(), importe, "YAPE", cuenta, AHORA);
    }

    @Test
    void conElPerfilProdNoArranca() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        assertThatThrownBy(() -> new SimuladorPago(new ResolutorSecretos(prod), JsonMapper.builder().build(),
                ZoneId.of("America/Lima"), prod)).isInstanceOf(IllegalStateException.class);
    }
}
