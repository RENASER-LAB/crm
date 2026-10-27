package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioWorker;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * La entrada de cada día en la agenda (specs/021), con el dominio real y el despachador real, en un evento
 * <b>gratuito</b> y en uno <b>de pago</b>: tres días separados, y se mira qué sale, y qué no, en cada víspera.
 * Solo corre con {@code TEST_CRM_JDBC_URL} (PostgreSQL aislado de pruebas): el despachador reclama con
 * {@code FOR UPDATE SKIP LOCKED}, que H2 no entiende; en H2 se omite como las otras pruebas del despachador.
 *
 * <p>Evento a las 18:00–21:00 con la configuración por defecto: la entrada de cada día sale a −24 h de su inicio
 * (la víspera a las 18:00), y es ahí donde la plantilla {@code entrada_dia} pregunta «¿vienes?».
 */
@Import(EntradasPorDiaIT.CanalGrabado.class)
@PostgresDisponible
@TestPropertySource(properties = {
        "renaser.gestion-eventos=true",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class EntradasPorDiaIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987000444";

    @Autowired private AsistenteRepository asistentes;
    @Autowired private AsistenteService estados;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;
    @Autowired private EnvioWorker worker;
    @Autowired private WhatsAppGateway gateway;

    private GatewayGrabador canal;
    private Evento evento;
    private LocalDate hoy;
    private DiaEvento jueves;
    private DiaEvento sabado;
    private DiaEvento lunes;

    @BeforeEach
    void preparar() {
        registro.leerDelDominio(dominio);
        canal = (GatewayGrabador) gateway;
        canal.limpiar();
        // Tope diario holgado: el reloj de la prueba no avanza y todo "ocurre" el mismo día real.
        evento = crearEvento("evento-gratis", 15, 60);
        hoy = LocalDate.now(zona);
        // Tres días con víspera propia (+3, +5 y +7 días): ninguna víspera cae en el día de otra.
        jueves = crearDia(evento, hoy.plusDays(3), LocalTime.of(18, 0), LocalTime.of(21, 0));
        sabado = crearDia(evento, hoy.plusDays(5), LocalTime.of(18, 0), LocalTime.of(21, 0));
        lunes = crearDia(evento, hoy.plusDays(7), LocalTime.of(18, 0), LocalTime.of(21, 0));
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
    }

    // ------------------------------------------------------------------ AC-01

    @ParameterizedTest(name = "AC-01 la victspera de cada dia llega solo la entrada de ese dia (pago={0})")
    @ValueSource(booleans = {false, true})
    void laVisperaDeCadaDiaLlegaSoloLaEntradaDeEseDia(boolean pago) throws Exception {
        UUID ana = inscribir(pago);
        if (pago) {
            pagar("PAGO-AC01");
        }
        assertThat(despacharHasta(reloj.instant())).containsExactly("confirmacion_inscripcion");

        // La víspera del jueves, 17:59: nada. A las 18:00: la entrada del jueves y de ningún otro día.
        assertThat(despacharHasta(en(jueves.getFecha().minusDays(1), 17, 59))).isEmpty();
        assertThat(despacharHasta(en(jueves.getFecha().minusDays(1), 18, 0))).containsExactly("entrada_evento");
        assertThat(enviadas(ana, "entrada_evento")).containsExactly(jueves.getId());

        // Lo mismo con el sábado y el lunes: cada víspera trae la suya.
        despacharHasta(en(jueves.getFecha(), 23, 0));
        assertThat(despacharHasta(en(sabado.getFecha().minusDays(1), 18, 0))).containsExactly("entrada_evento");
        assertThat(enviadas(ana, "entrada_evento")).containsExactlyInAnyOrder(jueves.getId(), sabado.getId());
        assertThat(pendientesDeDia(ana, lunes, "entrada_evento")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ AC-02

    @ParameterizedTest(name = "AC-02 «No podre» en un dia lo quita y cancela sus pendientes sin tocar los demas (pago={0})")
    @ValueSource(booleans = {false, true})
    void noPodreEnUnDiaLoQuitaYDejaLosDemasIntactos(boolean pago) throws Exception {
        UUID ana = inscribir(pago);
        if (pago) {
            pagar("PAGO-AC02");
        } else {
            estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");
        }
        assertThat(pendientesDeDia(ana, sabado, null)).isPositive();
        long delJueves = pendientesDeDia(ana, jueves, null);
        long delLunes = pendientesDeDia(ana, lunes, null);

        // Lo que hace la operación ELEGIR_DIAS del bot: queda en el jueves y el lunes.
        soltarDia(ana, sabado);

        assertThat(diasInscritos(ana)).containsExactlyInAnyOrder(jueves.getId(), lunes.getId());
        assertThat(pendientesDeDia(ana, sabado, null)).isZero();
        assertThat(pendientesDeDia(ana, jueves, null)).isEqualTo(delJueves);
        assertThat(pendientesDeDia(ana, lunes, null)).isEqualTo(delLunes);
        // En la víspera del sábado ya no sale nada; en la del lunes, su entrada.
        assertThat(despacharHasta(en(sabado.getFecha().minusDays(1), 18, 0))).contains("entrada_evento");
        assertThat(enviadas(ana, "entrada_evento")).doesNotContain(sabado.getId());
        assertThat(despacharHasta(en(lunes.getFecha().minusDays(1), 18, 0))).contains("entrada_evento");
        assertThat(enviadas(ana, "entrada_evento")).contains(lunes.getId());
    }

    // ------------------------------------------------------------------ AC-03

    @ParameterizedTest(name = "AC-03 «Confirmo» en un dia suprime su recordatorio lejano y solo el de ese dia (pago={0})")
    @ValueSource(booleans = {false, true})
    void confirmoEnUnDiaSuprimeSuRecordatorioLejano(boolean pago) throws Exception {
        recordarSinConfirmar();
        UUID ana = inscribir(pago);
        if (pago) {
            pagar("PAGO-AC03");
            // Pagar confirma toda la inscripción, así que ya no se distingue por día: la regla general.
            despacharHasta(en(sabado.getFecha().minusDays(1), 18, 0));
            assertThat(estadoDe(ana, sabado, "recordatorio_evento", -1440)).isEqualTo("SUPRIMIDO");
            return;
        }
        assertThat(estados.confirmarDia(ana, sabado.getId(), "prueba")).isTrue();

        // Día a día, como pasa el tiempo: el tope de mensajes por persona es diario.
        for (DiaEvento dia : List.of(jueves, sabado, lunes)) {
            despacharHasta(en(dia.getFecha().minusDays(1), 18, 0));
            despacharHasta(en(dia.getFecha(), 23, 0));
        }
        // El sábado confirmó: su «mañana es el evento» sobra. El jueves y el lunes siguen sin confirmar y lo reciben.
        assertThat(estadoDe(ana, sabado, "recordatorio_evento", -1440)).isEqualTo("SUPRIMIDO");
        assertThat(estadoDe(ana, jueves, "recordatorio_evento", -1440)).isEqualTo("ENVIADO");
        assertThat(estadoDe(ana, lunes, "recordatorio_evento", -1440)).isEqualTo("ENVIADO");
        // Su inscripción no cambió de estado: confirmar un día no confirma los demás.
        assertThat(asistentes.findById(ana).orElseThrow().getEstado().name()).isEqualTo("REGISTRADO");
    }

    // ------------------------------------------------------------------ utilidades

    /** Lo que hace {@code ELEGIR_DIAS} en el CRM al soltar un día: sus tickets, su inscripción y su agenda. */
    private void soltarDia(UUID ana, DiaEvento dia) {
        List<UUID> quedan = diasInscritos(ana).stream().filter(d -> !d.equals(dia.getId())).toList();
        estados.actualizarDias(ana, quedan, "prueba");
        eventosDominio.publishEvent(new com.renaser.crm.renaser_crm.shared.events.DiasDeAsistenteCambiados(
                ana, true, List.of(), List.of(dia.getId())));
    }

    @Autowired private org.springframework.context.ApplicationEventPublisher eventosDominio;

    private void pagar(String transaccion) throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "hottok-de-prueba")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"id":"aviso-%s","creation_date":1791900000000,"event":"PURCHASE_APPROVED","version":"2.0.0",
                                 "data":{"product":{"id":4512345,"name":"Taller"},
                                   "buyer":{"email":null,"name":"Ana Quispe","checkout_phone":"987000444","checkout_phone_code":"51"},
                                   "purchase":{"transaction":"%s","status":"APPROVED",
                                     "price":{"value":30.0,"currency_value":"PEN"},"origin":{"src":"evento-gratis"}}}}"""
                                .formatted(transaccion, transaccion)))
                .andExpect(status().isOk());
    }

    private void recordarSinConfirmar() {
        jdbc.sql("update crm.evento set recordar_sin_confirmar = true where id = ?").param(evento.getId()).update();
    }

    private UUID inscribir(boolean requierePago) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"evento-gratis","nombre":"Ana Quispe","telefono":"%s","requierePago":%s,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(TELEFONO, requierePago)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();
    }

    /** Lo que habría salido si el reloj llegara a {@code momento}: vence lo de hasta entonces y despacha. */
    private List<String> despacharHasta(Instant momento) {
        jdbc.sql("update crm.envio_programado set send_at = ? where estado = 'PENDIENTE' and send_at <= ?")
                .param(Timestamp.from(reloj.instant().minusSeconds(60)))
                .param(Timestamp.from(momento))
                .update();
        canal.limpiar();
        worker.despachar();
        return canal.plantillasEnOrden();
    }

    private Instant en(LocalDate fecha, int hora, int minuto) {
        return fecha.atTime(hora, minuto).atZone(zona).toInstant();
    }

    private String estadoDe(UUID asistente, DiaEvento dia, String plantilla, int offsetMin) {
        return jdbc.sql("select estado from crm.envio_programado where asistente_id = ? and dia_evento_id = ?"
                        + " and plantilla = ? and offset_min = ?")
                .params(asistente, dia.getId(), plantilla, offsetMin).query(String.class).single();
    }

    /** Los días de las filas de esa plantilla que ya salieron. */
    private List<UUID> enviadas(UUID asistente, String plantilla) {
        return jdbc.sql("select dia_evento_id from crm.envio_programado where asistente_id = ? and plantilla = ?"
                        + " and estado = 'ENVIADO'")
                .params(asistente, plantilla).query(UUID.class).list();
    }

    private long pendientesDeDia(UUID asistente, DiaEvento dia, String plantilla) {
        String filtro = plantilla == null ? "" : " and plantilla = '" + plantilla + "'";
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and dia_evento_id = ?"
                        + " and estado in ('PENDIENTE','DIFERIDO')" + filtro)
                .params(asistente, dia.getId()).query(Long.class).single();
    }

    private List<UUID> diasInscritos(UUID asistente) {
        return estados.diasDe(asistente);
    }

    @TestConfiguration
    static class CanalGrabado {

        @Bean
        @Primary
        WhatsAppGateway gatewayGrabador() {
            return new GatewayGrabador();
        }
    }
}
