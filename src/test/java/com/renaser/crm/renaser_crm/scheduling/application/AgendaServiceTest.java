package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * La agenda se construye desde los offsets del evento, nunca desde constantes en Java: estos
 * tests fijan una configuración distinta de la del vault y comprueban que los envíos se mueven
 * con ella.
 */
class AgendaServiceTest {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    private EnvioProgramadoRepository repositorio;
    private ProgramacionInsercion insercion;
    private MessagingContextSource contextos;
    private EventConfigSource eventos;
    private AgendaService agenda;
    private Clock reloj;

    @BeforeEach
    void preparar() {
        repositorio = mock(EnvioProgramadoRepository.class);
        insercion = mock(ProgramacionInsercion.class);
        contextos = mock(MessagingContextSource.class);
        eventos = mock(EventConfigSource.class);

        // Reloj fijo muy anterior al evento: nada llega tarde salvo cuando el test lo provoca.
        reloj = Clock.fixed(Instant.parse("2026-10-01T12:00:00Z"), LIMA);

        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(insercion.insertar(any())).willAnswer(inv -> inv.getArgument(0));

        agenda = construir(reloj);
    }

    private AgendaService construir(Clock conReloj) {
        ProgramacionEscritor escritor = new ProgramacionEscritor(
                insercion, new CanalMetricas(new SimpleMeterRegistry()), conReloj);
        SchedulingProperties propiedades = new SchedulingProperties(
                30, 5, new SchedulingProperties.Supresion(true, true));
        return new AgendaService(escritor, repositorio, contextos, eventos, propiedades, LIMA, conReloj, mock(com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados.class),
                com.renaser.crm.renaser_crm.shared.ports.ModalidadDeInscripcion.NINGUNA);
    }

    @Test
    @DisplayName("quien se inscribio sin recibir mensajes no tiene nada proactivo programado (specs/021)")
    void sinMensajesNoSeProgramaNada() {
        com.renaser.crm.renaser_crm.shared.ports.MessagingContext base = Fixtures.contexto();
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(
                new com.renaser.crm.renaser_crm.shared.ports.MessagingContext(base.asistenteId(), base.nombre(),
                        base.telefonoE164(), base.evento(), base.dias(), base.inscripcion(), false)));
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());

        agenda.programarConfirmacion(Fixtures.ASISTENTE);
        agenda.programarParaDias(Fixtures.ASISTENTE, List.of(Fixtures.DIA));
        agenda.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, java.util.UUID.randomUUID());
        agenda.programarConEntrada(Fixtures.ASISTENTE, Fixtures.DIA);

        org.mockito.Mockito.verifyNoInteractions(insercion);
    }

    @Test
    @DisplayName("ACEPTO tras pagar sin mensajes: la entrega pagada ya enviada no se reprograma a la vispera (specs/021, D4)")
    void entregaPagadaYaEnviadaNoSeReprograma() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        java.util.UUID ticket = java.util.UUID.randomUUID();
        given(repositorio.existsByAsistenteIdAndDiaEventoIdAndPlantillaAndTicketIdAndEstado(any(), any(), any(),
                org.mockito.ArgumentMatchers.eq(ticket),
                org.mockito.ArgumentMatchers.eq(com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio.ENVIADO)))
                .willReturn(true);

        agenda.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, ticket);

        org.mockito.Mockito.verifyNoInteractions(insercion);
        org.mockito.Mockito.verify(repositorio, org.mockito.Mockito.never()).cancelarEntregaPendienteDelTicket(any(),
                any(), any(), any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("ACEPTO con la entrega pagada pendiente de otro desfase: se cancela y la agenda normal programa la suya")
    void entregaPagadaPendienteConOtroDesfaseSeCancelaYSeProgramaLaNormal() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        java.util.UUID ticket = java.util.UUID.randomUUID();
        given(repositorio.cancelarEntregaPendienteDelTicket(any(), any(), any(), org.mockito.ArgumentMatchers.eq(ticket),
                org.mockito.ArgumentMatchers.anyInt())).willReturn(1);

        agenda.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, ticket);

        List<EnvioProgramadoEntity> creados = capturar(1);
        assertThat(creados.get(0).getPlantilla()).isEqualTo("entrada_evento");
        assertThat(creados.get(0).isAPedido()).isFalse();
    }

    @Test
    @DisplayName("ACEPTO con la entrega pagada pendiente del mismo desfase: se pasa a la hora normal y no se duplica")
    void entregaPagadaPendienteDelMismoDesfaseSePasaALaHoraNormal() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        java.util.UUID ticket = java.util.UUID.randomUUID();
        given(repositorio.reprogramarEntregaPendienteDelTicket(any(), any(), any(), org.mockito.ArgumentMatchers.eq(ticket),
                org.mockito.ArgumentMatchers.anyInt(), any())).willReturn(1);

        agenda.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, ticket);

        org.mockito.Mockito.verifyNoInteractions(insercion);
    }

    @Test
    @DisplayName("AsistenteRegistrado programa la confirmacion de inmediato")
    void registradoProgramaConfirmacionInmediata() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());

        agenda.programarConfirmacion(Fixtures.ASISTENTE);

        List<EnvioProgramadoEntity> creados = capturar(1);
        assertThat(creados.get(0).getPlantilla()).isEqualTo("confirmacion_registro");
        assertThat(creados.get(0).getOffsetMin()).isZero();
        assertThat(creados.get(0).getDiaEventoId()).isNull();
    }

    @Test
    @DisplayName("AsistenteConfirmado crea recordatorios, ubicacion y encuesta con los offsets del evento")
    void confirmadoCreaLosCuatroEnviosDelDia() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());

        agenda.programarParaDias(Fixtures.ASISTENTE, List.of(Fixtures.DIA));

        List<EnvioProgramadoEntity> creados = capturar(4);
        assertThat(creados)
                .extracting(EnvioProgramadoEntity::getPlantilla, EnvioProgramadoEntity::getOffsetMin)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("recordatorio_evento", -120),
                        org.assertj.core.groups.Tuple.tuple("recordatorio_evento", -60),
                        org.assertj.core.groups.Tuple.tuple("ubicacion_evento", -60),
                        org.assertj.core.groups.Tuple.tuple("encuesta_post_evento", 60));

        Instant inicio = LocalDate.of(2026, 10, 20).atTime(LocalTime.of(9, 0)).atZone(LIMA).toInstant();
        assertThat(creados.get(0).getSendAt()).isEqualTo(inicio.minus(Duration.ofMinutes(120)));
        assertThat(creados.get(1).getSendAt()).isEqualTo(inicio.minus(Duration.ofMinutes(60)));
        // La ubicacion va "con el ultimo recordatorio": el mas cercano al inicio.
        assertThat(creados.get(2).getSendAt()).isEqualTo(creados.get(1).getSendAt());

        Instant fin = LocalDate.of(2026, 10, 20).atTime(LocalTime.of(18, 0)).atZone(LIMA).toInstant();
        assertThat(creados.get(3).getSendAt()).isEqualTo(fin.plus(Duration.ofMinutes(60)));
    }

    @Test
    @DisplayName("cambiar los offsets del evento mueve los envios: no hay 120 ni 60 en el codigo")
    void losOffsetsSalenDeLaConfiguracion() {
        EventConfig config = Fixtures.eventConfig(List.of(4, 3), 2, 1);
        given(eventos.load(Fixtures.SLUG)).willReturn(config);

        agenda.programarParaDias(Fixtures.ASISTENTE, List.of(Fixtures.DIA));

        assertThat(capturar(4))
                .extracting(EnvioProgramadoEntity::getOffsetMin)
                .containsExactly(-4, -3, -3, 1);
    }

    @Test
    @DisplayName("TicketEmitido programa la entrada de cada dia la vispera, a la misma hora del inicio")
    void ticketEmitidoProgramaLaEntradaLaVispera() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        java.util.UUID ticketId = java.util.UUID.randomUUID();

        agenda.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, ticketId);

        EnvioProgramadoEntity qr = capturar(1).get(0);
        assertThat(qr.getPlantilla()).isEqualTo("entrada_evento");
        assertThat(qr.getTicketId()).isEqualTo(ticketId);
        // El dia empieza a las 9:00 del 20/10: la entrada sale el 19/10 a las 9:00 y el desfase queda en 24 h.
        assertThat(qr.getSendAt()).isEqualTo(
                LocalDate.of(2026, 10, 19).atTime(LocalTime.of(9, 0)).atZone(LIMA).toInstant());
        assertThat(qr.getOffsetMin()).isEqualTo(-1440);
    }

    @Test
    @DisplayName("la hora de la vispera cae en horario de contacto: ni antes de las 8:00 ni despues de las 19:00")
    void laVisperaCaeEnHorarioDeContacto() {
        Instant temprano = LocalDate.of(2026, 10, 20).atTime(LocalTime.of(6, 0)).atZone(LIMA).toInstant();
        Instant tarde = LocalDate.of(2026, 10, 20).atTime(LocalTime.of(21, 0)).atZone(LIMA).toInstant();

        assertThat(agenda.momentoDeLaEntrada(temprano, 30)).isEqualTo(
                LocalDate.of(2026, 10, 19).atTime(LocalTime.of(8, 0)).atZone(LIMA).toInstant());
        assertThat(agenda.momentoDeLaEntrada(tarde, 30)).isEqualTo(
                LocalDate.of(2026, 10, 19).atTime(LocalTime.of(19, 0)).atZone(LIMA).toInstant());
    }

    @Test
    @DisplayName("quien se inscribe despues de la vispera la recibe a -qr_min del inicio, como antes")
    void despuesDeLaVisperaSaleAMenosQrMin() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        Instant ahora = LocalDate.of(2026, 10, 19).atTime(LocalTime.of(20, 0)).atZone(LIMA).toInstant();
        AgendaService tarde = construir(Clock.fixed(ahora, LIMA));

        tarde.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, java.util.UUID.randomUUID());

        EnvioProgramadoEntity qr = capturar(1).get(0);
        assertThat(qr.getOffsetMin()).isEqualTo(-30);
        assertThat(qr.getSendAt()).isEqualTo(
                LocalDate.of(2026, 10, 20).atTime(LocalTime.of(9, 0)).atZone(LIMA).toInstant()
                        .minus(Duration.ofMinutes(30)));
    }

    @Test
    @DisplayName("un evento que configura qr_min de un dia o mas conserva su hora")
    void unQrMinDeUnDiaConservaSuHora() {
        Instant inicio = LocalDate.of(2026, 10, 20).atTime(LocalTime.of(18, 0)).atZone(LIMA).toInstant();

        assertThat(agenda.momentoDeLaEntrada(inicio, 1440)).isEqualTo(inicio.minus(Duration.ofHours(24)));
        assertThat(agenda.momentoDeLaEntrada(inicio, 2880)).isEqualTo(inicio.minus(Duration.ofHours(48)));
    }

    /**
     * La regla que decide si alguien entra al evento: quien se registra 20 minutos antes del
     * inicio recibe su QR igualmente, con {@code send_at = now()}, en vez de perderlo porque
     * la hora calculada ya pasó.
     */
    @Test
    @DisplayName("envio tardio: si send_at ya paso, se envia ahora y queda marcado como tarde")
    void envioTardioSeMueveAAhora() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());

        // Veinte minutos antes del inicio: el QR (-30 min) ya deberia haber salido.
        Instant ahora = LocalDate.of(2026, 10, 20).atTime(LocalTime.of(8, 40)).atZone(LIMA).toInstant();
        AgendaService tarde = construir(Clock.fixed(ahora, LIMA));

        tarde.programarQr(Fixtures.ASISTENTE, Fixtures.DIA, java.util.UUID.randomUUID());

        EnvioProgramadoEntity qr = capturar(1).get(0);
        assertThat(qr.isTarde()).isTrue();
        assertThat(qr.getSendAt()).isEqualTo(ahora);
    }

    @Test
    @DisplayName("sin contexto de P2 no se programa nada, y no revienta")
    void sinContextoNoProgramaNada() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.empty());

        agenda.programarConfirmacion(Fixtures.ASISTENTE);

        org.mockito.Mockito.verify(insercion, org.mockito.Mockito.never()).insertar(any());
    }

    @Test
    @DisplayName("un dia que no esta en la configuracion se omite con aviso")
    void diaDesconocidoSeOmite() {
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());

        agenda.programarParaDias(Fixtures.ASISTENTE, List.of(java.util.UUID.randomUUID()));

        org.mockito.Mockito.verify(insercion, org.mockito.Mockito.never()).insertar(any());
    }

    private List<EnvioProgramadoEntity> capturar(int cantidad) {
        var captor = org.mockito.ArgumentCaptor.forClass(EnvioProgramadoEntity.class);
        org.mockito.Mockito.verify(insercion, org.mockito.Mockito.times(cantidad))
                .insertar(captor.capture());
        return captor.getAllValues();
    }
}
