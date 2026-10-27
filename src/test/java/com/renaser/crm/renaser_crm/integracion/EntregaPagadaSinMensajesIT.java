package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.Consentimiento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.scheduling.application.AgendaService;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioWorker;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.ticketing.TicketService;

/**
 * La entrada de quien eligió «sin recibir mensajes» y paga (specs/021, D4), con el dominio real, la agenda real, el gate
 * real y el despachador real: la entrada de cada día que no ha pasado le llega una sola vez, por el origen
 * {@code ENTREGA_PAGADA}, y nada más (ni recordatorios, ni ubicación, ni encuesta, ni bienvenida). Quien sí aceptó
 * mensajes y paga no cambia: su entrada sale la víspera por la agenda y conserva sus recordatorios.
 */
@Import({EntregaPagadaSinMensajesIT.CanalGrabado.class, EntregaPagadaSinMensajesIT.Ventana.class})
@PostgresDisponible
@TestPropertySource(properties = {
        "renaser.gestion-eventos=true",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class EntregaPagadaSinMensajesIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987000555";
    static final AtomicBoolean VENTANA_ABIERTA = new AtomicBoolean(false);

    @Autowired private AsistenteRepository asistentes;
    @Autowired private ConsentimientoRepository consentimientos;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;
    @Autowired private EnvioWorker worker;
    @Autowired private WhatsAppGateway gateway;
    @Autowired private AgendaService agenda;
    @Autowired private TicketService tickets;

    private GatewayGrabador canal;
    private Evento evento;
    private LocalDate pasado;
    private LocalDate primero;
    private LocalDate segundo;

    @BeforeEach
    void preparar() {
        registro.leerDelDominio(dominio);
        canal = (GatewayGrabador) gateway;
        canal.limpiar();
        VENTANA_ABIERTA.set(false);
        evento = crearEvento("evento-pagado-sm", 15, 6);
        pasado = LocalDate.now(zona).minusDays(2);
        primero = LocalDate.now(zona).plusDays(3);
        segundo = LocalDate.now(zona).plusDays(4);
        crearDia(evento, pasado, LocalTime.of(18, 0), LocalTime.of(21, 0));
        crearDia(evento, primero, LocalTime.of(18, 0), LocalTime.of(21, 0));
        crearDia(evento, segundo, LocalTime.of(18, 0), LocalTime.of(21, 0));
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
        VENTANA_ABIERTA.set(false);
    }

    @Test
    void siPagaSinMensajesRecibeUnaEntradaPorDiaVigenteYNadaMas() throws Exception {
        UUID ana = inscribir(true, true);

        assertThat(plantillasProgramadas(ana)).as("antes de pagar no hay nada").isEmpty();
        pagar("PAGO-SM1");

        // Solo la entrada, de los dos días que no han pasado: el de hace dos días no se programa.
        assertThat(plantillasProgramadas(ana)).containsExactly("entrada_evento", "entrada_evento");
        assertThat(jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and dia_evento_id is not null"
                + " and plantilla = 'entrada_evento' and dia_evento_id = (select id from crm.dia_evento where evento_id = ?"
                + " and fecha = ?)").params(ana, evento.getId(), pasado).query(Long.class).single()).isZero();

        List<String> salio = despachar(reloj.instant());

        assertThat(salio).hasSize(2);
        assertThat(canal.plantillasEnOrden()).containsExactly("entrada_evento", "entrada_evento");
        assertThat(origenesDeLoEnviado(ana)).containsExactly("ENTREGA_PAGADA", "ENTREGA_PAGADA");
        assertThat(filasConEstado(ana, "ENVIADO")).isEqualTo(2);
    }

    @Test
    void unPagoRepetidoNoDuplicaLaEntrada() throws Exception {
        UUID ana = inscribir(true, true);
        pagar("PAGO-SM2");
        assertThat(despachar(reloj.instant())).hasSize(2);

        pagar("PAGO-SM2");
        // Aunque el mismo ticket se anuncie otra vez, la agenda no admite una segunda fila.
        List<UUID> tickets = jdbc.sql("select id from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(ana).query(UUID.class).list();
        List<UUID> dias = jdbc.sql("select dia_evento_id from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(ana).query(UUID.class).list();
        for (int i = 0; i < tickets.size(); i++) {
            assertThat(agenda.programarEntregaPagada(ana, dias.get(i), tickets.get(i))).isFalse();
        }

        assertThat(despachar(reloj.instant())).isEmpty();
        assertThat(plantillasProgramadas(ana)).hasSize(2);
        assertThat(origenesDeLoEnviado(ana)).hasSize(2);
    }

    @Test
    void sinPagoNoSaleNada() throws Exception {
        UUID ana = inscribir(true, true);

        assertThat(despachar(reloj.instant().plus(Duration.ofDays(10)))).isEmpty();
        assertThat(plantillasProgramadas(ana)).isEmpty();
    }

    @Test
    void siAceptaConLaEntregaPendienteLaMandaLaAgendaNormalYSaleUnaSolaPorDia() throws Exception {
        UUID ana = inscribir(true, true);
        pagar("PAGO-SM4");
        assertThat(plantillasProgramadas(ana)).containsExactly("entrada_evento", "entrada_evento");

        acepto(ana);

        // Sigue habiendo una sola entrada por día, pendiente, y ya no sale ahora sino a la víspera de cada día.
        assertThat(filasQr(ana, "PENDIENTE")).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and plantilla = 'entrada_evento'")
                .param(ana).query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and send_at > ?")
                .params(ana, java.sql.Timestamp.from(reloj.instant().plusSeconds(3600))).query(Long.class).single())
                .isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and estado = 'PENDIENTE'"
                + " and offset_min = -1440").param(ana).query(Long.class).single()).isEqualTo(2);

        despachar(en(segundo.plusDays(1), 23, 0));

        assertThat(origenesDeLoEnviado(ana)).hasSize(2).doesNotContain("ENTREGA_PAGADA");
        assertThat(filasQr(ana, "ENVIADO")).isEqualTo(2);
        // Volver a anunciar no repite nada.
        acepto(ana);
        assertThat(despachar(en(segundo.plusDays(1), 23, 30))).isEmpty();
        assertThat(origenesDeLoEnviado(ana)).hasSize(2);
    }

    @Test
    void siAceptaConLaEntregaYaEnviadaNoSeReprogramaLaDeLaVispera() throws Exception {
        UUID ana = inscribir(true, true);
        pagar("PAGO-SM5");
        assertThat(despachar(reloj.instant())).hasSize(2);

        acepto(ana);

        assertThat(filasQr(ana, "PENDIENTE")).isZero();
        assertThat(filasQr(ana, "ENVIADO")).isEqualTo(2);
        assertThat(despachar(en(segundo.plusDays(1), 23, 0))).isEmpty();
        assertThat(origenesDeLoEnviado(ana)).containsExactly("ENTREGA_PAGADA", "ENTREGA_PAGADA");
    }

    /** ACEPTO: queda el consentimiento aceptado y se vuelven a anunciar sus entradas vigentes, como hace la operación. */
    private void acepto(UUID asistente) {
        if (!consentimientos.existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(asistente)) {
            consentimientos.save(new Consentimiento(asistente, true, "v1", "Autorizo la entrada y los recordatorios.",
                    "190.0.0.1", CanalOrigen.WHATSAPP, reloj.instant()));
        }
        tickets.anunciarVigentes(asistente);
    }

    private long filasQr(UUID asistente, String estado) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and estado = ?"
                + " and plantilla = 'entrada_evento'").params(asistente, estado).query(Long.class).single();
    }

    @Test
    void unEventoGratuitoSinMensajesSigueSinRecibirNada() throws Exception {
        UUID ana = inscribir(false, true);

        assertThat(jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ?").param(ana)
                .query(Long.class).single()).isPositive();
        assertThat(plantillasProgramadas(ana)).isEmpty();
        assertThat(despachar(reloj.instant().plus(Duration.ofDays(10)))).isEmpty();
        assertThat(origenesDeLoEnviado(ana)).isEmpty();
    }

    @Test
    void control_quienAceptoMensajesYPagaQuedaIgualQueAntes() throws Exception {
        UUID luis = inscribir(true, false);
        pagar("PAGO-SM3");

        List<String> plantillas = plantillasProgramadas(luis);
        // La entrada de cada día por la agenda, a su víspera (no ahora), más sus recordatorios.
        assertThat(plantillas.stream().filter("entrada_evento"::equals).count()).isEqualTo(2);
        assertThat(plantillas).anyMatch(p -> p.startsWith("recordatorio"));
        assertThat(jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and plantilla = 'entrada_evento'"
                + " and send_at > ?").params(luis, java.sql.Timestamp.from(reloj.instant().plusSeconds(3600)))
                .query(Long.class).single()).as("la víspera, no al pagar").isEqualTo(2);

        despachar(en(segundo.plusDays(1), 23, 0));

        assertThat(origenesDeLoEnviado(luis)).isNotEmpty().doesNotContain("ENTREGA_PAGADA");
        assertThat(jdbc.sql("select count(*) from crm.whatsapp_outbox where origen = 'ENTREGA_PAGADA'")
                .query(Long.class).single()).isZero();
    }

    // ------------------------------------------------------------------ utilidades

    /**
     * Se inscribe por el intake con consentimiento y, si eligió «sin recibir mensajes», queda como lo deja el bot (specs/021):
     * el consentimiento aceptado deja de valer, hay uno no aceptado y la agenda no tiene nada programado.
     */
    private UUID inscribir(boolean requierePago, boolean sinMensajes) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"evento-pagado-sm","nombre":"Ana Quispe","telefono":"%s","requierePago":%s,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(TELEFONO, requierePago)))
                .andExpect(status().isCreated());
        UUID id = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();
        if (sinMensajes) {
            jdbc.sql("update crm.consentimiento set revocado_en = ? where asistente_id = ?")
                    .params(java.sql.Timestamp.from(reloj.instant()), id).update();
            consentimientos.save(new Consentimiento(id, false, "v1", "Prefiero no recibir mensajes.", "190.0.0.1",
                    CanalOrigen.LANDING, reloj.instant()));
            jdbc.sql("delete from crm.envio_programado where asistente_id = ?").param(id).update();
        }
        return id;
    }

    private void pagar(String transaccion) throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "hottok-de-prueba")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"id":"aviso-%s","creation_date":1791900000000,"event":"PURCHASE_APPROVED","version":"2.0.0",
                                 "data":{"product":{"id":4512345,"name":"Taller"},
                                   "buyer":{"email":null,"name":"Ana Quispe","checkout_phone":"987000555","checkout_phone_code":"51"},
                                   "purchase":{"transaction":"%s","status":"APPROVED",
                                     "price":{"value":30.0,"currency_value":"PEN"},"origin":{"src":"evento-pagado-sm"}}}}"""
                                .formatted(transaccion, transaccion)))
                .andExpect(status().isOk());
    }

    /** Lo que habría salido si el reloj llegara a {@code momento}: adelanta lo que vence conservando el orden. */
    private List<String> despachar(Instant momento) {
        momento = momento.plusSeconds(10);
        long adelanto = Math.max(0, Duration.between(reloj.instant(), momento).toSeconds()) + 60;
        jdbc.sql("update crm.envio_programado set send_at = send_at - make_interval(secs => ?)"
                        + " where estado = 'PENDIENTE' and send_at <= ?")
                .param((double) adelanto).param(java.sql.Timestamp.from(momento)).update();
        canal.limpiar();
        worker.despachar();
        return canal.envios().stream().map(GatewayGrabador.Envio::tipo).toList();
    }

    private Instant en(LocalDate dia, int hora, int minuto) {
        return dia.atTime(hora, minuto).atZone(zona).toInstant();
    }

    private List<String> plantillasProgramadas(UUID asistente) {
        return jdbc.sql("select plantilla from crm.envio_programado where asistente_id = ? order by plantilla, send_at")
                .param(asistente).query(String.class).list();
    }

    private long filasConEstado(UUID asistente, String estado) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and estado = ?")
                .params(asistente, estado).query(Long.class).single();
    }

    private List<String> origenesDeLoEnviado(UUID asistente) {
        return jdbc.sql("select origen from crm.whatsapp_outbox where asistente_id = ? order by creado_en")
                .param(asistente).query(String.class).list();
    }

    @TestConfiguration
    static class CanalGrabado {

        @Bean
        @Primary
        WhatsAppGateway gatewayGrabador() {
            return new GatewayGrabador();
        }
    }

    /** La ventana de 24 h está cerrada (nunca nos escribió) y las plantillas están aprobadas. */
    @TestConfiguration
    static class Ventana {

        @Bean
        @Primary
        ChannelPolicy ventanaDeLaPrueba() {
            return new ChannelPolicy() {
                @Override
                public boolean ventanaAbierta(UUID conversacionId) {
                    return VENTANA_ABIERTA.get();
                }

                @Override
                public boolean ventanaAbiertaPorTelefono(String telefonoE164) {
                    return VENTANA_ABIERTA.get();
                }

                @Override
                public EstadoPlantilla estadoDe(String plantilla) {
                    return EstadoPlantilla.APROBADA;
                }

                @Override
                public boolean tierPermite(int destinatariosHoy) {
                    return true;
                }
            };
        }
    }
}
