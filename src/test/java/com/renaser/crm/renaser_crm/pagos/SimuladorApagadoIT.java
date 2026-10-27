package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.pagos.proveedores.SimuladorPago;

/** AC-14 (specs/018): apagado, como en producción, el simulador no existe y su endpoint responde 404. */
@TestPropertySource(properties = "renaser.pagos.simulador.habilitado=false")
class SimuladorApagadoIT extends PruebaDeIntegracion {

    @Autowired
    private ApplicationContext contexto;

    @Test
    void apagadoNoHaySimuladorNiSePuedePagarConEl() throws Exception {
        assertThat(contexto.getBeanNamesForType(SimuladorPago.class)).isEmpty();
        mvc.perform(post("/api/admin/simulador-pagos/RN-ABCDEF/pagar")).andExpect(status().isNotFound());
    }
}
