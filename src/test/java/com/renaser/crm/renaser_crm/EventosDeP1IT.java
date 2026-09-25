package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.FeedbackRepository;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.Auditoria;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteCancelo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEligioDias;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.events.FlowRespondido;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckinRepository;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

/** Lo que publica P1 aplicado al dominio, validando siempre contra el estado actual. */
class EventosDeP1IT extends PruebaDeIntegracion {

    @Autowired
    private ApplicationEventPublisher publicador;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private AsistenteService asistenteService;

    @Autowired
    private TicketCheckinRepository tickets;

    @Autowired
    private TicketService ticketService;

    @Autowired
    private FeedbackRepository feedbacks;

    @Autowired
    private AuditoriaRepository auditorias;

    @Test
    void confirmarEmiteUnTicketPorDiaInscrito() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        asistenteService.asegurarInscripcion(ana.getId(), dia.getId());

        publicador.publishEvent(new AsistenteConfirmo(ana.getId(), dia.getId()));

        assertThat(estadoDe(ana)).isEqualTo(Estado.CONFIRMADO);
        assertThat(tickets.findByAsistenteId(ana.getId())).hasSize(1);
    }

    @Test
    void cancelarDejaElEstadoEnCancelado() {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");

        publicador.publishEvent(new AsistenteCancelo(ana.getId()));

        assertThat(estadoDe(ana)).isEqualTo(Estado.CANCELADO);
    }

    @Test
    void confirmarSobreUnaBajaSeRechazaYSeAudita() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        publicador.publishEvent(new AsistenteSolicitoBaja("+51999888777"));

        publicador.publishEvent(new AsistenteConfirmo(ana.getId(), dia.getId()));

        assertThat(estadoDe(ana)).isEqualTo(Estado.BAJA);
        assertThat(auditorias.findAll().stream()
                .filter(a -> Acciones.TRANSICION_RECHAZADA.equals(a.getAccion()))
                .map(Auditoria::getMotivo))
                .contains("ESTADO_TERMINAL_BAJA");
        assertThat(tickets.findByAsistenteId(ana.getId())).isEmpty();
    }

    @Test
    void elFlowDeFeedbackGuardaYPasaARespondio() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        asistenteService.asegurarInscripcion(ana.getId(), dia.getId());
        asistenteService.confirmar(ana.getId(), dia.getId(), "test", null);
        asistenteService.marcarAsistio(ana.getId(), "test", null);

        publicador.publishEvent(new FlowRespondido(ana.getId(), "feedback_evento",
                Map.of("calificacion", 5, "bien", "El café", "mejorar", "Las sillas")));

        assertThat(estadoDe(ana)).isEqualTo(Estado.RESPONDIO);
        assertThat(feedbacks.findByAsistenteId(ana.getId())).isPresent()
                .get()
                .satisfies(f -> {
                    assertThat(f.getCalificacion()).isEqualTo(5);
                    assertThat(f.getBien()).isEqualTo("El café");
                });
    }

    @Test
    void elFlowDeDiasReemplazaLaInscripcion() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento uno = crearDia(evento, java.time.LocalDate.now(zona).plusDays(2),
                java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0));
        DiaEvento dos = crearDia(evento, java.time.LocalDate.now(zona).plusDays(3),
                java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0));
        Asistente ana = registrar(evento, "+51999888777");
        asistenteService.asegurarInscripcion(ana.getId(), uno.getId());

        publicador.publishEvent(new FlowRespondido(ana.getId(), "seleccion_dias",
                Map.of("dias", java.util.List.of(dos.getId().toString()))));

        assertThat(asistenteService.diasDe(ana.getId())).containsExactly(dos.getId());
    }

    @Test
    void laBajaSuprimeElTelefonoNoElAsistente() {
        Evento uno = crearEvento("congreso", 15, 4);
        Evento otro = crearEvento("taller", 15, 4);
        Asistente enUno = registrar(uno, "+51999888777");
        Asistente enOtro = registrar(otro, "+51999888777");

        publicador.publishEvent(new AsistenteSolicitoBaja("999 888 777"));

        assertThat(estadoDe(enUno)).isEqualTo(Estado.BAJA);
        assertThat(estadoDe(enOtro)).isEqualTo(Estado.BAJA);
        assertThat(jdbc.sql("select count(*) from crm.supresion_global where"
                + " telefono_normalizado = '+51999888777'").query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    void aQuienPidioLaBajaSeLeEmiteElTicketPeroNoSeLeAnuncia() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        asistenteService.asegurarInscripcion(ana.getId(), dia.getId());
        publicador.publishEvent(new AsistenteSolicitoBaja("+51999888777"));

        ticketService.reemitir(ana.getId(), dia.getId());

        // El ticket existe: si aparece en la puerta tiene que poder entrar.
        assertThat(tickets.findByAsistenteId(ana.getId())).hasSize(1);
        // Pero no se publica TicketEmitido, así que nadie le programa un WhatsApp.
        assertThat(auditorias.findAll().stream()
                .filter(a -> Acciones.TICKET_NO_ANUNCIADO.equals(a.getAccion()))
                .map(Auditoria::getMotivo))
                .containsExactly("BAJA");
    }

    @Test
    void elegirDiasDelAgenteDescartaLosDeOtroEvento() {
        Evento evento = crearEvento("congreso", 15, 4);
        Evento ajeno = crearEvento("taller", 15, 4);
        DiaEvento propio = crearDiaFuturo(evento);
        DiaEvento deOtro = crearDiaFuturo(ajeno);
        Asistente ana = registrar(evento, "+51999888777");

        publicador.publishEvent(new AsistenteEligioDias(ana.getId(), List.of(propio.getId(), deOtro.getId())));

        assertThat(asistenteService.diasDe(ana.getId())).containsExactly(propio.getId());
    }

    @Test
    void reenviarQrReemiteElTicketVigenteDeQuienConfirmo() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        asistenteService.asegurarInscripcion(ana.getId(), dia.getId());
        publicador.publishEvent(new AsistenteConfirmo(ana.getId(), dia.getId()));

        publicador.publishEvent(new AsistentePidioReenvioQr(ana.getId(), null));

        assertThat(tickets.findByAsistenteId(ana.getId())).hasSize(2)
                .filteredOn(t -> !t.estaInvalidado()).hasSize(1);
    }

    /**
     * El ticket se emite al registrarse: quien nunca pulsó «Confirmo» también tiene entrada. Y
     * pedirla es confirmar: es lo que manda el formulario, y ahí ya marcó «me comprometo».
     */
    @Test
    void reenviarQrTambienAQuienSoloSeRegistroYLaConfirma() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        asistenteService.asegurarInscripcion(ana.getId(), dia.getId());
        ticketService.emitirSiFalta(ana.getId(), dia.getId());

        publicador.publishEvent(new AsistentePidioReenvioQr(ana.getId(), null));

        assertThat(tickets.findByAsistenteId(ana.getId())).hasSize(2)
                .filteredOn(t -> !t.estaInvalidado()).hasSize(1);
        assertThat(estadoDe(ana)).isEqualTo(Estado.CONFIRMADO);
    }

    @Test
    void quienCanceloNoRecibeEntradaNueva() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");
        ticketService.emitirSiFalta(ana.getId(), dia.getId());
        publicador.publishEvent(new AsistenteCancelo(ana.getId()));

        publicador.publishEvent(new AsistentePidioReenvioQr(ana.getId(), null));

        assertThat(tickets.findByAsistenteId(ana.getId())).hasSize(1);
        assertThat(estadoDe(ana)).isEqualTo(Estado.CANCELADO); // pedir un QR no la reconfirma
    }

    @Test
    void reenviarQrSinTicketNoCreaEntradasYSeAudita() {
        Evento evento = crearEvento("congreso", 15, 4);
        crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "+51999888777");

        publicador.publishEvent(new AsistentePidioReenvioQr(ana.getId(), null));

        assertThat(tickets.findByAsistenteId(ana.getId())).isEmpty();
        assertThat(auditorias.findAll().stream()
                .filter(a -> Acciones.ACCION_AGENTE_RECHAZADA.equals(a.getAccion()))
                .map(Auditoria::getMotivo))
                .contains("SIN_TICKET_VIGENTE");
    }

    private Asistente registrar(Evento evento, String telefono) {
        return asistentes.save(Asistente.registrar(evento.getId(), "Ana Quispe", telefono, null,
                reloj.instant()));
    }

    private Estado estadoDe(Asistente asistente) {
        return asistentes.findById(asistente.getId()).map(Asistente::getEstado).orElse(null);
    }

    private UUID id(Asistente asistente) {
        return asistente.getId();
    }
}
