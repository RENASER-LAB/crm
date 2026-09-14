package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;

/** {@code POST /api/intake}: consentimiento, idempotencia, supresión y cierre de registro. */
class IntakeIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999888777";

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Autowired
    private ApplicationEventPublisher publicador;

    @Test
    void elMismoRegistroDosVecesDejaUnSoloAsistente() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", "999 888 777", true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("REGISTRADO"))
                .andExpect(jsonPath("$.diasInscritos.length()").value(1));

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", "+51999888777", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diasInscritos.length()").value(1));

        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).hasSize(1);
    }

    @Test
    void sinConsentimientoNoSeEscribeNada() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", TELEFONO, false)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SIN_CONSENTIMIENTO"));

        assertThat(asistentes.count()).isZero();
        assertThat(consentimientos.count()).isZero();
    }

    @Test
    void laBajaSobreviveAUnRegistroNuevo() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", TELEFONO, true)))
                .andExpect(status().isCreated());

        // Lo que publicaría P1 al leer "BAJA" en WhatsApp.
        publicador.publishEvent(new AsistenteSolicitoBaja(TELEFONO));

        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO))
                .allMatch(a -> a.getEstado() == Estado.BAJA);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", TELEFONO, true)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SUPRIMIDO"));

        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).hasSize(1);
    }

    @Test
    void elRegistroCierraAntesDelInicioDelDia() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(9, 0),
                LocalTime.of(18, 0));

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", TELEFONO, true)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REGISTRO_CERRADO"));

        assertThat(asistentes.count()).isZero();
    }

    @Test
    void unTelefonoIlegibleEs400() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", "123", true)))
                .andExpect(status().isBadRequest());
    }

    private String cuerpo(String slug, String telefono, boolean aceptado) {
        return """
                {"eventoSlug":"%s","nombre":"Ana Quispe","telefono":"%s",
                 "email":"ana@example.com",
                 "consentimiento":{"aceptado":%s,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.",
                   "ip":"190.0.0.1","canalOrigen":"LANDING"},
                 "origen":{"utm_source":"landing","ctwa_clid":null}}
                """.formatted(slug, telefono, aceptado);
    }
}
