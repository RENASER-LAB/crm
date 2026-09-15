package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.ticketing.CheckinService;
import com.renaser.crm.renaser_crm.ticketing.NoShowJob;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Panel del evento y cierre del día. */
class MetricasYNoShowIT extends PruebaDeIntegracion {

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private AsistenteService asistenteService;

    @Autowired
    private TicketService tickets;

    @Autowired
    private CheckinService checkin;

    @Autowired
    private NoShowJob noShowJob;

    @Autowired
    private org.springframework.context.ApplicationEventPublisher publicador;

    @Test
    void lasMetricasCuentanLoQueVeLaConsola() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);

        Asistente entra = alta(evento, dia, "+51999888777");
        Asistente noEntra = alta(evento, dia, "+51999888778");
        asistenteService.confirmar(entra.getId(), dia.getId(), "test", null);
        asistenteService.confirmar(noEntra.getId(), dia.getId(), "test", null);

        TicketCheckin ticket = tickets.emitirSiFalta(entra.getId(), dia.getId());
        checkin.escanear(ticket.getToken(), "puerta-1", Instant.now());

        mvc.perform(get("/api/eventos/" + evento.getId() + "/metricas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrados").value(2))
                .andExpect(jsonPath("$.confirmados").value(2))
                .andExpect(jsonPath("$.escaneados").value(1))
                .andExpect(jsonPath("$.noShow").value(0))
                .andExpect(jsonPath("$.porDia[0].inscritos").value(2))
                .andExpect(jsonPath("$.porDia[0].escaneados").value(1));
    }

    @Test
    void alCerrarElDiaQuienNoEscaneoQuedaNoShow() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento ayer = crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(9, 0),
                LocalTime.of(18, 0));
        Asistente ana = alta(evento, ayer, "+51999888777");
        asistenteService.confirmar(ana.getId(), ayer.getId(), "test", null);

        int marcados = noShowJob.ejecutar();

        assertThat(marcados).isEqualTo(1);
        assertThat(asistentes.findById(ana.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.NO_SHOW);
    }

    @Test
    void quienEscaneoNoEsNoShow() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento ayer = crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(9, 0),
                LocalTime.of(18, 0));
        Asistente ana = alta(evento, ayer, "+51999888777");
        asistenteService.confirmar(ana.getId(), ayer.getId(), "test", null);
        TicketCheckin ticket = tickets.emitirSiFalta(ana.getId(), ayer.getId());
        // Entró una hora antes de que cerrara el día: con el token todavía vigente.
        checkin.escanear(ticket.getToken(), "puerta-1", ayer.finEn(zona).minusSeconds(3600));

        assertThat(noShowJob.ejecutar()).isZero();
        assertThat(asistentes.findById(ana.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.ASISTIO);
    }

    /**
     * El cierre del día no puede resucitar a nadie: quien pidió la baja sigue en {@code BAJA}, no
     * pasa a {@code NO_SHOW}. Es la misma regla de terminalidad, aplicada desde un job.
     */
    @Test
    void elCierreDelDiaNoTocaAQuienEstaEnBaja() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento ayer = crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(9, 0),
                LocalTime.of(18, 0));
        Asistente confirmada = alta(evento, ayer, "+51999888777");
        Asistente deBaja = alta(evento, ayer, "+51999888779");
        asistenteService.confirmar(confirmada.getId(), ayer.getId(), "test", null);
        asistenteService.confirmar(deBaja.getId(), ayer.getId(), "test", null);
        publicador.publishEvent(new AsistenteSolicitoBaja("+51999888779"));
        assertThat(asistentes.findById(deBaja.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.BAJA);

        assertThat(noShowJob.ejecutar()).as("solo la confirmada").isEqualTo(1);

        assertThat(asistentes.findById(confirmada.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.NO_SHOW);
        assertThat(asistentes.findById(deBaja.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.BAJA);
    }

    /** Pasarlo dos veces no cambia nada: {@code NO_SHOW} ya no admite la transición otra vez. */
    @Test
    void elJobEsIdempotente() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento ayer = crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(9, 0),
                LocalTime.of(18, 0));
        Asistente ana = alta(evento, ayer, "+51999888777");
        asistenteService.confirmar(ana.getId(), ayer.getId(), "test", null);

        assertThat(noShowJob.ejecutar()).isEqualTo(1);
        assertThat(noShowJob.ejecutar()).as("segunda pasada").isZero();
    }

    private Asistente alta(Evento evento, DiaEvento dia, String telefono) {
        Asistente asistente = asistentes.save(Asistente.registrar(evento.getId(), "Ana " + telefono,
                telefono, null, reloj.instant()));
        asistenteService.asegurarInscripcion(asistente.getId(), dia.getId());
        return asistente;
    }
}
