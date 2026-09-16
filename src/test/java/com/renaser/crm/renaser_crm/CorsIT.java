package com.renaser.crm.renaser_crm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * El permiso que deja a la landing de Systeme.io registrar gente.
 *
 * <p>Sin la cabecera {@code Access-Control-Allow-Origin} en la respuesta al {@code OPTIONS}, el
 * navegador descarta el {@code POST} antes de mandarlo: el formulario se ve bien, nadie queda
 * inscrito y no sale ningún correo. Es un fallo silencioso, así que conviene que una prueba lo
 * sujete.
 */
@TestPropertySource(properties =
        "renaser.cors.origenes=https://renaser.systeme.io, https://www.renaser.pe")
class CorsIT extends PruebaDeIntegracion {

    @Test
    @DisplayName("el origen de la landing puede registrar")
    void elOrigenDeLaLandingEstaPermitido() throws Exception {
        mvc.perform(options("/api/intake")
                        .header("Origin", "https://renaser.systeme.io")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin",
                        "https://renaser.systeme.io"));
    }

    @Test
    @DisplayName("la lista admite varios orígenes: la landing y el dominio de marketing")
    void admiteVariosOrigenes() throws Exception {
        mvc.perform(options("/api/intake")
                        .header("Origin", "https://www.renaser.pe")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://www.renaser.pe"));
    }

    @Test
    @DisplayName("un origen que no está en la lista no recibe permiso")
    void elOrigenDesconocidoNoPasa() throws Exception {
        mvc.perform(options("/api/intake")
                        .header("Origin", "https://sitio-de-otro.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("el webhook de WhatsApp queda fuera: ahí no entra un navegador")
    void elWebhookNoAbreCors() throws Exception {
        mvc.perform(options("/webhooks/whatsapp")
                        .header("Origin", "https://renaser.systeme.io")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
