package com.renaser.crm.renaser_crm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * Sin el interruptor, la API de gestión no existe. Es lo que evita que un despliegue automático
 * la publique antes de que el Caddyfile del servidor la ponga detrás de la clave del panel.
 */
@TestPropertySource(properties = "renaser.gestion-eventos=false")
class GestionEventosApagadaIT extends PruebaDeIntegracion {

    @Test
    @DisplayName("apagada por defecto: /api/admin/eventos, bot, kpis, panel, interesados, contactos y oportunidades no responden")
    void noExisteSinElInterruptor() throws Exception {
        mvc.perform(get("/api/admin/eventos")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/bot/menu")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/kpis")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/panel/canales")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/panel/indicadores")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/campanas/" + java.util.UUID.randomUUID() + "/flyer")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/interesados")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/contactos")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/oportunidades").param("eventoId", java.util.UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
    }
}
