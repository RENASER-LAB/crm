package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.Consentimiento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioWorker;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEstadoCambiado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.events.TicketEmitido;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * CP1 — el esqueleto andante, sobre el dominio <b>real</b> de P2.
 *
 * <pre>
 *   AsistenteRegistrado  -&gt; confirmacion
 *   AsistenteConfirmado  -&gt; recordatorios + ubicacion + encuesta
 *   TicketEmitido        -&gt; qr_acceso
 * </pre>
 *
 * <p>El evento, sus días y la persona se crean con las entidades de P2, así que los
 * {@code diaEventoId} que viajan en los eventos son los de verdad. Antes esta prueba los
 * inventaba; en cuanto P2 entregó su dominio, los inventados dejaron de existir y la prueba
 * dejó de significar nada.
 *
 * <p><b>Lo único que sigue siendo un stand-in es {@code MessagingContextSource}</b>, que P2
 * todavía no implementa. Aquí se rellena a mano con los datos reales recién creados: eso
 * muestra, campo por campo, lo que esa implementación tendrá que devolver.
 */
@Import(CicloCompletoCP1IT.CanalGrabado.class)
@PostgresDisponible
@org.springframework.test.context.TestPropertySource(properties = {
        // PostgreSQL real, no el H2 del perfil `test`: el worker de la agenda reclama con
        // FOR UPDATE SKIP LOCKED, que es de PostgreSQL. En H2 la consulta ni se prepara.
        "spring.datasource.url=jdbc:postgresql://localhost:5434/renaser?currentSchema=crm",
        "spring.datasource.username=crm_app",
        "spring.datasource.password=crm_app",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        // Los workers no arrancan solos: cada prueba dispara el ciclo cuando le toca.
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class CicloCompletoCP1IT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987000222";

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Autowired
    private RegistroMessagingContext contextos;

    @Autowired
    private ApplicationEventPublisher publicador;

    @Autowired
    private EnvioProgramadoRepository agenda;

    @Autowired
    private EnvioWorker worker;

    @Autowired
    private WhatsAppGateway gateway;

    @Autowired
    private TicketService tickets;

    private GatewayGrabador grabador;
    private Evento evento;
    private DiaEvento dia;
    private UUID asistenteId;

    @BeforeEach
    void prepararDominioReal() {
        grabador = (GatewayGrabador) gateway;
        grabador.limpiar();
        contextos.limpiar();

        // Slug "demo": es la unica nota que existe en vault/eventos/, y de ahi salen los offsets.
        evento = crearEvento("demo", 15, 6);
        // Dentro de dos días: nada vence todavía salvo la confirmación, que es inmediata.
        dia = crearDia(evento, LocalDate.now(zona).plusDays(2), LocalTime.of(9, 0), LocalTime.of(18, 0));

        Asistente maria = asistentes.save(Asistente.registrar(evento.getId(), "María", TELEFONO,
                null, reloj.instant()));
        consentimientos.save(new Consentimiento(maria.getId(), true, "v1", "Acepto", null,
                CanalOrigen.LANDING, reloj.instant()));
        asistenteId = maria.getId();

        registrarContexto(Estado.REGISTRADO);
    }

    /** Lo que {@code MessagingContextSource} tendrá que devolver cuando P2 lo implemente. */
    private void registrarContexto(Estado estado) {
        contextos.registrar(new MessagingContext(
                asistenteId, "María", TELEFONO,
                new MessagingContext.Evento(evento.getId(), evento.getSlug(), evento.getNombre(),
                        evento.getSede()),
                List.of(new MessagingContext.Dia(dia.getId(), dia.getFecha(), dia.getInicio(),
                        dia.getFin())),
                new MessagingContext.Inscripcion(estado, List.of(dia.getId()))));
    }

    @Test
    @DisplayName("AsistenteRegistrado programa la confirmacion y el worker la envia")
    void registroProduceConfirmacion() {
        publicador.publishEvent(new AsistenteRegistrado(asistenteId, evento.getId(), List.of(dia.getId())));

        assertThat(plantillas()).containsExactly("confirmacion_registro");

        worker.despachar();

        // El canal de esta prueba da todas las plantillas por aprobadas, así que sale la
        // confirmación con otro tono (confirmacion_inscripcion) en lugar de la de siempre: la fila
        // de agenda sigue siendo confirmacion_registro y es la que queda ENVIADA.
        assertThat(grabador.plantillasEnOrden()).contains("confirmacion_inscripcion");
        assertThat(estadoDe("confirmacion_registro")).isEqualTo(EstadoEnvio.ENVIADO);
    }

    @Test
    @DisplayName("AsistenteConfirmado y TicketEmitido completan el ciclo en el orden del contrato")
    void confirmarProgramaElRestoDelCiclo() {
        publicador.publishEvent(new AsistenteRegistrado(asistenteId, evento.getId(), List.of(dia.getId())));
        confirmar();

        // El orden es el de send_at: la entrada sale la víspera (specs/021), luego los recordatorios y, al final, la encuesta.
        assertThat(plantillas()).containsExactly(
                "confirmacion_registro",
                "entrada_evento",
                "recordatorio_evento",
                "recordatorio_evento",
                "ubicacion_evento",
                "encuesta_post_evento");
    }

    @Test
    @DisplayName("procesar el mismo evento dos veces no duplica la agenda")
    void eventoRepetidoNoDuplicaEnvios() {
        publicador.publishEvent(new AsistenteRegistrado(asistenteId, evento.getId(), List.of(dia.getId())));
        confirmar();
        int trasPrimera = plantillas().size();

        confirmar();

        assertThat(plantillas()).hasSize(trasPrimera);
    }

    @Test
    @DisplayName("el recordatorio mas lejano se suprime si la persona ya confirmo")
    void confirmadoSuprimeElRecordatorioLejano() {
        publicador.publishEvent(new AsistenteRegistrado(asistenteId, evento.getId(), List.of(dia.getId())));
        confirmar();

        EnvioProgramadoEntity lejano = filas().stream()
                .filter(f -> f.getPlantilla().equals("recordatorio_evento"))
                .min((a, b) -> Integer.compare(a.getOffsetMin(), b.getOffsetMin()))
                .orElseThrow();
        adelantar(lejano);

        worker.despachar();

        assertThat(recargar(lejano).getEstado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
        assertThat(recargar(lejano).getMotivo()).contains("CONFIRMADO");
    }

    @Test
    @DisplayName("CANCELADO deja en CANCELADO todo lo pendiente, sin tocar lo ya enviado")
    void cancelarVaciaLaAgenda() {
        publicador.publishEvent(new AsistenteRegistrado(asistenteId, evento.getId(), List.of(dia.getId())));
        worker.despachar();
        confirmar();
        grabador.limpiar();

        registrarContexto(Estado.CANCELADO);
        publicador.publishEvent(new AsistenteEstadoCambiado(asistenteId, Estado.CONFIRMADO, Estado.CANCELADO));

        assertThat(filas()).anyMatch(f -> f.getEstado() == EstadoEnvio.ENVIADO);
        assertThat(filas()).filteredOn(f -> f.getEstado() != EstadoEnvio.ENVIADO)
                .isNotEmpty()
                .allMatch(f -> f.getEstado() == EstadoEnvio.CANCELADO);

        worker.despachar();
        assertThat(grabador.envios()).isEmpty();
    }

    /**
     * Quien se registra después de la hora del QR no se puede quedar sin él: el envío calculado
     * ya pasó, así que se manda ahora. Es la diferencia entre entrar al evento y quedarse fuera.
     */
    @Test
    @DisplayName("registro tardio: el QR se reprograma a ahora en vez de perderse")
    void registroTardioNoPierdeElQr() {
        // Un día que empieza dentro de un minuto: el QR (a −30 min) ya debería haber salido.
        DiaEvento inminente = crearDia(evento, LocalDate.now(zona),
                LocalTime.now(zona).plusMinutes(1).withSecond(0).withNano(0),
                LocalTime.now(zona).plusMinutes(30).withSecond(0).withNano(0));
        dia = inminente;
        registrarContexto(Estado.CONFIRMADO);

        publicador.publishEvent(new TicketEmitido(asistenteId, inminente.getId(), UUID.randomUUID()));

        EnvioProgramadoEntity qr = filas().stream()
                .filter(f -> f.getPlantilla().equals("entrada_evento"))
                .findFirst()
                .orElseThrow();
        assertThat(qr.isTarde()).isTrue();

        worker.despachar();
        assertThat(grabador.plantillasEnOrden()).contains("entrada_evento");
    }

    /**
     * La persona pidió su entrada otra vez y P2 reemitió el ticket. La entrada pendiente del ticket
     * anterior ya no abre la puerta: se cancela, y la nueva sale ahora, no a −qr_min.
     */
    @Test
    @DisplayName("un QR reemitido cancela el pendiente del ticket viejo y sale ya")
    void qrReemitidoSaleYaYCancelaElViejo() {
        confirmar();
        UUID ticketViejo = entradaUnica().getTicketId();

        UUID nuevo = tickets.reemitir(asistenteId, dia.getId()).getId();

        List<EnvioProgramadoEntity> entradas = filas().stream()
                .filter(f -> f.getPlantilla().equals("entrada_evento"))
                .toList();
        assertThat(entradas).hasSize(2);
        assertThat(entradas).filteredOn(f -> f.getTicketId().equals(ticketViejo)).singleElement()
                .satisfies(viejo -> {
                    assertThat(recargar(viejo).getEstado()).isEqualTo(EstadoEnvio.CANCELADO);
                    assertThat(recargar(viejo).getMotivo()).isEqualTo("REEMPLAZADO_POR_REEMISION");
                });
        assertThat(entradas).filteredOn(f -> f.getTicketId().equals(nuevo)).singleElement()
                .satisfies(reemitido -> {
                    assertThat(reemitido.getEstado()).isEqualTo(EstadoEnvio.PENDIENTE);
                    assertThat(reemitido.isTarde()).isFalse();
                    assertThat(reemitido.isAPedido()).isTrue();
                    assertThat(reemitido.getSendAt()).isBeforeOrEqualTo(reloj.instant());
                });

        worker.despachar();
        assertThat(grabador.plantillasEnOrden()).containsOnlyOnce("entrada_evento");
    }

    // ------------------------------------------------------------------ utilidades

    /**
     * Lo que hace P2 al recibir {@code AsistenteConfirmo}. El ticket lo emite {@code ticketing} al
     * oír {@code AsistenteConfirmado}: fabricar aquí otro sería un segundo ticket para el mismo
     * día, que es una reemisión y no una confirmación.
     */
    private void confirmar() {
        registrarContexto(Estado.CONFIRMADO);
        publicador.publishEvent(new AsistenteConfirmado(asistenteId, List.of(dia.getId())));
    }

    private EnvioProgramadoEntity entradaUnica() {
        return filas().stream().filter(f -> f.getPlantilla().equals("entrada_evento")).findFirst().orElseThrow();
    }

    /** Vence una fila sin esperar: mueve su hora al pasado. */
    private void adelantar(EnvioProgramadoEntity fila) {
        jdbc.sql("update crm.envio_programado set send_at = ? where id = ?")
                .param(java.sql.Timestamp.from(reloj.instant().minusSeconds(60)))
                .param(fila.getId())
                .update();
    }

    private EnvioProgramadoEntity recargar(EnvioProgramadoEntity fila) {
        return agenda.findById(fila.getId()).orElseThrow();
    }

    private List<EnvioProgramadoEntity> filas() {
        return agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId);
    }

    private List<String> plantillas() {
        return filas().stream().map(EnvioProgramadoEntity::getPlantilla).toList();
    }

    private EstadoEnvio estadoDe(String plantilla) {
        return filas().stream()
                .filter(f -> f.getPlantilla().equals(plantilla))
                .map(EnvioProgramadoEntity::getEstado)
                .findFirst()
                .orElseThrow();
    }

    /** Graba lo que habría salido, para poder afirmar sobre el orden exacto de los envíos. */
    @TestConfiguration
    static class CanalGrabado {

        @Bean
        @Primary
        WhatsAppGateway gatewayGrabador() {
            return new GatewayGrabador();
        }
    }
}
