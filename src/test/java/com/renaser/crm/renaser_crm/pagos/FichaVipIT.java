package com.renaser.crm.renaser_crm.pagos;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago;

/** Spec 042, C-06 (A-01, FR-30): quien pagó queda Confirmado y su ficha trae la insignia VIP; quien no pagó no la tiene. */
class FichaVipIT extends CapturaDePagoBase {

    @Autowired private ValidarCapturaDePago validar;

    @Test
    @DisplayName("la ficha trae vip=true solo cuando hay una orden PAGADA, y la etapa es Confirmado")
    void insigniaVip() throws Exception {
        UUID ana = inscrita();
        ordenPendiente(ana);
        mvc.perform(get("/api/admin/contactos/" + ana)).andExpect(status().isOk()).andExpect(jsonPath("$.vip").value(false));

        validar.validar(capturaPendiente(ana, campana.getId()), "Lucía", "k");

        mvc.perform(get("/api/admin/contactos/" + ana)).andExpect(status().isOk()).andExpect(jsonPath("$.vip").value(true))
                .andExpect(jsonPath("$.inscripciones[0].etapa").value("CONFIRMADO"));
    }
}
