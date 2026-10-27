package com.renaser.crm.renaser_crm.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MotivoDecision;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

/**
 * La excepción del gate para la entrada pagada (specs/021, D4): quien eligió «sin recibir mensajes» no tiene
 * consentimiento, y aun así {@code ENTREGA_PAGADA} deja pasar la plantilla de su entrada, y nada más.
 */
class PolicyGateEntregaPagadaTest {

    private static final String TELEFONO = "+51999000111";
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final Instant AHORA = Instant.parse("2026-10-27T15:00:00Z");

    private final UUID asistenteId = UUID.randomUUID();
    private final UUID eventoId = UUID.randomUUID();
    private final AsistenteRepository asistentes = mock(AsistenteRepository.class);
    private final ConsentimientoRepository consentimientos = mock(ConsentimientoRepository.class);
    private final SupresionGlobalRepository supresiones = mock(SupresionGlobalRepository.class);
    private final EventoRepository eventos = mock(EventoRepository.class);
    private final DiaEventoRepository dias = mock(DiaEventoRepository.class);
    private final PagosConfirmados pagos = mock(PagosConfirmados.class);
    private final AuditoriaRepository auditorias = mock(AuditoriaRepository.class);
    private final ChannelPolicy canal = mock(ChannelPolicy.class);
    private final Asistente persona = mock(Asistente.class);
    private PolicyGateImpl gate;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void preparar() {
        TelefonoNormalizador normalizador = mock(TelefonoNormalizador.class);
        given(normalizador.normalizar(anyString())).willReturn(TELEFONO);
        given(persona.getId()).willReturn(asistenteId);
        given(persona.getEventoId()).willReturn(eventoId);
        given(persona.getEstado()).willReturn(Estado.CONFIRMADO);
        given(asistentes.findByTelefonoNormalizado(TELEFONO)).willReturn(List.of(persona));
        // «Sin recibir mensajes»: ningún consentimiento aceptado y vigente.
        given(consentimientos.existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(asistenteId)).willReturn(false);
        given(pagos.tienePagoConfirmado(asistenteId)).willReturn(true);
        Evento evento = mock(Evento.class);
        given(evento.getZona()).willReturn(LIMA);
        given(evento.getSlug()).willReturn("congreso");
        given(evento.getTopeMensajesDia()).willReturn(4);
        given(eventos.findById(eventoId)).willReturn(Optional.of(evento));
        diasDelEvento(LocalDate.of(2026, 10, 28));
        given(canal.ventanaAbierta(any())).willReturn(false);
        given(canal.estadoDe(anyString())).willReturn(EstadoPlantilla.APROBADA);
        given(canal.tierPermite(anyInt())).willReturn(true);
        ObjectProvider<ChannelPolicy> proveedor = mock(ObjectProvider.class);
        given(proveedor.getIfAvailable()).willReturn(canal);
        ConversacionLookup conversaciones = mock(ConversacionLookup.class);
        given(conversaciones.porTelefono(any())).willReturn(Optional.empty());
        EventConfigSource configuracion = mock(EventConfigSource.class);
        given(configuracion.load(any())).willThrow(new IllegalStateException("sin vault"));
        gate = new PolicyGateImpl(asistentes, consentimientos, supresiones, eventos, dias, pagos,
                mock(AuditoriaService.class), auditorias, proveedor, conversaciones, normalizador, configuracion,
                Clock.fixed(AHORA, ZoneOffset.UTC), LIMA, new MockEnvironment());
    }

    private void diasDelEvento(LocalDate... fechas) {
        List<DiaEvento> lista = Arrays.stream(fechas)
                .map(f -> new DiaEvento(UUID.randomUUID(), eventoId, f, LocalTime.of(9, 0), LocalTime.of(18, 0)))
                .toList();
        given(dias.findByEventoIdOrderByFechaAsc(eventoId)).willReturn(lista);
    }

    private Decision entrega(String plantilla) {
        return gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, plantilla, OrigenEnvio.ENTREGA_PAGADA, asistenteId));
    }

    @Test
    void dejaPasarLaEntradaDeQuienPagoAunqueNoDioConsentimiento() {
        assertThat(entrega("qr_acceso").esAutorizado()).isTrue();
        assertThat(entrega("entrada_evento").esAutorizado()).isTrue();
    }

    @Test
    void nuncaDejaPasarLaEntradaConPreguntaNiOtraPlantilla() {
        for (String otra : List.of("entrada_dia", "recordatorio_evento", "ubicacion_evento", "encuesta_post_evento",
                "confirmacion_registro")) {
            Decision d = entrega(otra);
            assertThat(d.esAutorizado()).as(otra).isFalse();
            assertThat(d.motivo()).as(otra).isEqualTo(MotivoDecision.SIN_CONSENTIMIENTO);
        }
    }

    @Test
    void sinPagoConfirmadoSigueBloqueada() {
        given(pagos.tienePagoConfirmado(asistenteId)).willReturn(false);

        assertThat(entrega("qr_acceso").motivo()).isEqualTo(MotivoDecision.SIN_CONSENTIMIENTO);
    }

    @Test
    void siElEventoYaTerminoSigueBloqueada() {
        diasDelEvento(LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 26));

        assertThat(entrega("qr_acceso").motivo()).isEqualTo(MotivoDecision.SIN_CONSENTIMIENTO);
    }

    @Test
    void cualquierOtroOrigenSigueBloqueadoSinConsentimiento() {
        for (OrigenEnvio origen : List.of(OrigenEnvio.AGENDA, OrigenEnvio.A_PEDIDO, OrigenEnvio.CONSOLA,
                OrigenEnvio.AGENTE, OrigenEnvio.MENU)) {
            Decision d = gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, "qr_acceso", origen, asistenteId));
            assertThat(d.esAutorizado()).as(origen.name()).isFalse();
        }
        // Y con el origen de la entrega pagada pero con texto libre: tampoco.
        Decision texto = gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Hola", OrigenEnvio.ENTREGA_PAGADA, asistenteId));
        assertThat(texto.esAutorizado()).isFalse();
    }

    @Test
    void laBajaDeQuienPagoGanaSiempre() {
        given(supresiones.existsByTelefonoNormalizado(TELEFONO)).willReturn(true);

        assertThat(entrega("qr_acceso").resultado()).isEqualTo(Decision.Resultado.SUPRIMIDO);
    }

    @Test
    void unaPersonaEnBajaNoRecibeNada() {
        given(persona.getEstado()).willReturn(Estado.BAJA);

        assertThat(entrega("qr_acceso").esAutorizado()).isFalse();
    }
}
