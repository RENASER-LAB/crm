package com.renaser.crm.renaser_crm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.attendee.Evento;

/**
 * Regresion de produccion (23 sep): con el CORS activo para la landing, Guardar un evento
 * respondia 403 sin dejar rastro en el log. Detras de Caddy la app ve su propio host
 * (app:8080) y el navegador manda Origin https://crm...: para Spring es una peticion de otro
 * origen, y PUT no estaba entre los metodos permitidos.
 */
@TestPropertySource(properties = "renaser.cors.origenes=*")
class CorsConsolaIT extends PruebaDeIntegracion {

    private static final String ORIGEN_PUBLICO = "https://crm.23-21-173-90.sslip.io";

    @Test
    @DisplayName("la consola guarda un evento aunque el navegador mande Origin (como en produccion)")
    void guardarConOrigin() throws Exception {
        Evento evento = crearEvento("con-origin", 15, 4);
        crearDia(evento, LocalDate.now().plusDays(3), LocalTime.of(17, 0), LocalTime.of(23, 59));

        mvc.perform(put("/api/admin/eventos/" + evento.getId())
                        .header("Origin", ORIGEN_PUBLICO)
                        .header("Authorization", "Basic cHVlcnRhOmNsYXZl")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Evento","publicado":true,"lugar":{"sede":"Arequipa","direccion":"Clinica Renaser"},
                                 "mensajeria":{"recordatoriosMin":[1440,120],"qrMin":1440,"encuestaPostMin":120,"topeMensajesDia":4,"cierreRegistroMin":15},
                                 "info":[]}"""))
                .andExpect(status().isOk());
    }
}
