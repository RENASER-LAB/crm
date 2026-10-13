package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.events.TicketEmitido;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/** {@code POST /api/intake}: consentimiento, idempotencia, supresión y cierre de registro. */
@RecordApplicationEvents
class IntakeIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999888777";

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Autowired
    private ApplicationEventPublisher publicador;

    @Autowired
    private ApplicationEvents publicados;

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

    /**
     * Importar una hoja: la persona queda inscrita, pero el CRM no le escribe. Sin confirmación
     * programada y sin entrada, así que tampoco hay QR en la agenda.
     */
    @Test
    void unaImportacionQuedaInscritaSinEntradaNiMensajesProgramados() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"congreso","nombre":"Ana Quispe","telefono":"%s",
                         "consentimiento":{"aceptado":true,"textoVersion":"hoja-2026-09",
                           "textoAceptado":"Formulario de la landing","canalOrigen":"IMPORTACION"},
                         "origen":{"utm_source":"landing cusco · viernes 2"}}""".formatted(TELEFONO)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("REGISTRADO"))
                .andExpect(jsonPath("$.diasInscritos.length()").value(1))
                .andExpect(jsonPath("$.tickets.length()").value(0));

        var asistente = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();
        assertThat(jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ?")
                .param(asistente.getId()).query(Long.class).single()).isZero();
        // Lo que decide los mensajes: sin confirmación para la agenda y ninguna entrada emitida.
        assertThat(publicados.stream(AsistenteRegistrado.class)).singleElement()
                .extracting(AsistenteRegistrado::enElChat).isEqualTo(true);
        assertThat(publicados.stream(TicketEmitido.class)).isEmpty();
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'ASISTENTE_REGISTRADO'")
                .query(String.class).single()).contains("IMPORTACION").contains("landing cusco");
    }

    @Test
    void desdeLaLandingSiSeProgramanConfirmacionYEntrada() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", TELEFONO, true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tickets.length()").value(1));

        assertThat(publicados.stream(AsistenteRegistrado.class)).singleElement()
                .extracting(AsistenteRegistrado::enElChat).isEqualTo(false);
        assertThat(publicados.stream(TicketEmitido.class)).hasSize(1);
    }

    /**
     * Contrato (specs/009): {@code requierePago} es opcional. En true, el registro queda hecho y con su
     * confirmación, pero sin entrada: la emite el webhook de Hotmart cuando el pago se aprueba.
     */
    @Test
    void unEventoDePagoRegistraSinEntradaHastaQueSePague() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);

        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("congreso", TELEFONO, true).replace("\"origen\"", "\"requierePago\":true,\"origen\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("REGISTRADO"))
                .andExpect(jsonPath("$.diasInscritos.length()").value(1))
                .andExpect(jsonPath("$.tickets.length()").value(0));

        assertThat(publicados.stream(AsistenteRegistrado.class)).singleElement()
                .extracting(AsistenteRegistrado::enElChat).isEqualTo(false);
        assertThat(publicados.stream(TicketEmitido.class)).isEmpty();
        assertThat(consentimientos.findAll()).hasSize(1);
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
