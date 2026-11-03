package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioWorker;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * Los recordatorios de un evento <b>gratuito</b> en el tiempo, con el dominio real y el despachador real:
 * la persona se inscribe hoy en un evento que es dentro de 3 días (el «20» para el «23») y se mira qué sale,
 * y qué no, en cada momento. El reloj no se mueve: se «adelanta» la agenda, poniendo en el pasado lo que
 * vence hasta ese momento, y se despacha como lo haría el worker.
 *
 * <p>Evento a las 18:00–21:00 con la configuración por defecto: entrada y recordatorio a −24 h, recordatorio
 * y ubicación a −2 h, encuesta 2 h después del fin.
 */
@Import(RecordatoriosEnElTiempoIT.CanalGrabado.class)
@PostgresDisponible
@TestPropertySource(properties = {
        "renaser.gestion-eventos=true",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class RecordatoriosEnElTiempoIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987000333";

    /** Un día del evento no cruza la medianoche ({@link DiaEvento#finEn}): lo más tarde que puede terminar. */
    private static final LocalTime ULTIMO_SEGUNDO = LocalTime.of(23, 59, 59);

    @Autowired private AsistenteRepository asistentes;
    @Autowired private AsistenteService estados;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;
    @Autowired private EnvioWorker worker;
    @Autowired private WhatsAppGateway gateway;
    @Autowired private com.renaser.crm.renaser_crm.consent.ConsentimientoRepository consentimientos;

    private GatewayGrabador canal;
    private Evento evento;

    @BeforeEach
    void preparar() {
        registro.leerDelDominio(dominio);
        canal = (GatewayGrabador) gateway;
        canal.limpiar();
        evento = crearEvento("evento-gratis", 15, 6);
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
    }

    @Test
    void quienConfirmaRecibeCadaMensajeASuHoraYNadaAntes() throws Exception {
        LocalDate fecha = LocalDate.now(zona).plusDays(3);
        DiaEvento dia = crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir();
        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        // Hoy: solo la confirmación del registro.
        assertThat(despacharHasta(reloj.instant())).containsExactly("confirmacion_inscripcion");
        // La víspera a las 17:59: todavía nada.
        assertThat(despacharHasta(en(fecha.minusDays(1), 17, 59))).isEmpty();
        // La víspera a las 18:00: la entrada. El recordatorio de −24 h no sale porque ya confirmó (regla del contrato).
        assertThat(despacharHasta(en(fecha.minusDays(1), 18, 0))).containsExactly("entrada_evento");
        assertThat(estadoDe(ana, "recordatorio_evento", -1440)).isEqualTo("SUPRIMIDO");
        // El día, 16:00: recordatorio y ubicación.
        assertThat(despacharHasta(en(fecha, 16, 0))).containsExactlyInAnyOrder("recordatorio_evento", "ubicacion_evento");
        // Al terminar (21:00) todavía no; a las 23:00 la encuesta.
        assertThat(despacharHasta(en(fecha, 21, 0))).isEmpty();
        assertThat(despacharHasta(en(fecha, 23, 0))).containsExactly("encuesta_post_evento");
        assertThat(pendientes(ana)).isEmpty();
        assertThat(dia.getId()).isNotNull();
    }

    @Test
    void conElInterruptorApagadoQuienNoConfirmaRecibeLaEntradaPeroNingunRecordatorio() throws Exception {
        LocalDate fecha = LocalDate.now(zona).plusDays(3);
        crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir();

        List<String> todo = new ArrayList<>(despacharHasta(reloj.instant()));
        todo.addAll(despacharHasta(en(fecha, 23, 0)));

        // Apagado (los eventos de antes de V44): recordatorios, ubicación y encuesta solo al CONFIRMAR.
        assertThat(todo).containsExactly("confirmacion_inscripcion", "entrada_evento");
        assertThat(pendientes(ana)).isEmpty();
    }

    @Test
    void conElInterruptorEncendidoQuienNoConfirmaRecibeCadaMensajeASuHora() throws Exception {
        recordarSinConfirmar();
        LocalDate fecha = LocalDate.now(zona).plusDays(3);
        crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir();

        assertThat(despacharHasta(reloj.instant())).containsExactly("confirmacion_inscripcion");
        assertThat(despacharHasta(en(fecha.minusDays(1), 17, 59))).isEmpty();
        // Sin confirmar, el de −24 h sí sale: es el «¿vienes mañana?» que le falta a quien no tocó «Confirmo».
        assertThat(despacharHasta(en(fecha.minusDays(1), 18, 0)))
                .containsExactlyInAnyOrder("entrada_evento", "recordatorio_evento");
        assertThat(despacharHasta(en(fecha, 16, 0))).containsExactlyInAnyOrder("recordatorio_evento", "ubicacion_evento");
        assertThat(despacharHasta(en(fecha, 23, 0))).containsExactly("encuesta_post_evento");
        assertThat(pendientes(ana)).isEmpty();
    }

    @Test
    void conElInterruptorEncendidoConfirmarDespuesNoDuplicaNada() throws Exception {
        recordarSinConfirmar();
        crearDia(evento, LocalDate.now(zona).plusDays(3), LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir();
        List<String> antes = programados(ana);

        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        assertThat(programados(ana)).containsExactlyElementsOf(antes);
    }

    @Test
    void conElInterruptorEncendidoNadaVencidoSeMandaAQuienSeInscribeTarde() throws Exception {
        recordarSinConfirmar();
        // Empieza dentro de 3 h, a cualquier hora que corra: pasadas las 21:00 ese día es mañana.
        crearDiaDesde(ahoraEnLaZona().plusHours(3).truncatedTo(ChronoUnit.MINUTES), Duration.ofMinutes(30));
        UUID ana = inscribir();

        // La entrada vencida sale ya (sin ella no entra), pero el «falta un día» no existe: ni se programa.
        assertThat(despacharHasta(reloj.instant())).containsExactlyInAnyOrder("confirmacion_inscripcion", "entrada_evento");
        assertThat(programados(ana)).doesNotContain("recordatorio_evento:-1440");
        assertThat(estadoDe(ana, "recordatorio_evento", -120)).isEqualTo("PENDIENTE");
    }

    @Test
    void unEventoNuevoNaceRecordandoAQuienNoConfirmaYSePuedeApagar() throws Exception {
        String id = com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/admin/eventos")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Taller nuevo\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/eventos/" + id))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.mensajeria.recordarSinConfirmar").value(true));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/eventos/" + id)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"nombre":"Taller nuevo","publicado":false,
                                 "mensajeria":{"recordatoriosMin":[1440,120],"qrMin":1440,"encuestaPostMin":120,
                                   "topeMensajesDia":8,"cierreRegistroMin":-180,"recordarSinConfirmar":false}}"""))
                .andExpect(status().isOk());
        assertThat(jdbc.sql("select recordar_sin_confirmar from crm.evento where id = ?::uuid").param(id)
                .query(Boolean.class).single()).isFalse();
    }

    @Test
    void quienSeInscribeTresHorasAntesRecibeLoVencidoEnElMomento() throws Exception {
        Instant ahora = reloj.instant();
        // Empieza dentro de 3 h, a cualquier hora que corra: pasadas las 21:00 ese día es mañana.
        crearDiaDesde(ahoraEnLaZona().plusHours(3).truncatedTo(ChronoUnit.MINUTES), Duration.ofHours(1));
        UUID ana = inscribir();
        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        // Lo que ya venció (entrada y recordatorio de −24 h) se programa para ahora, marcado como tardío.
        List<String> ahoraMismo = despacharHasta(ahora);
        assertThat(ahoraMismo).contains("confirmacion_inscripcion", "entrada_evento");
        // El de −24 h llega tarde pero, como confirmó, igual se suprime: no le dice «mañana» el mismo día.
        assertThat(ahoraMismo).doesNotContain("recordatorio_evento");
        assertThat(estadoDe(ana, "recordatorio_evento", -1440)).isEqualTo("SUPRIMIDO");
        // El de −2 h sigue a su hora.
        assertThat(estadoDe(ana, "recordatorio_evento", -120)).isEqualTo("PENDIENTE");
    }

    @Test
    void confirmarDespuesDeQueElEventoPasoNoMandaNada() throws Exception {
        recordarSinConfirmar();
        DiaEvento ayer = crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscritaSinEntrada(ayer);
        despacharHasta(reloj.instant());

        // Toca «Confirmo» en un mensaje viejo: el evento ya fue. Ni entrada, ni recordatorios, ni ubicación, ni encuesta.
        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        assertThat(despacharHasta(reloj.instant())).isEmpty();
        assertThat(pendientes(ana)).isEmpty();
    }

    @Test
    void confirmarConElEventoEnCursoSoloMandaLaEntradaYLaUbicacion() throws Exception {
        // Empezó hace media hora y termina en dos, sin cruzar la medianoche: cerca de las 00:00 empezó a las 00:00
        // y cerca de las 24:00 termina a las 23:59:59. En el último minuto del día se espera al siguiente.
        LocalDateTime ahora = ahoraConMargenEnElDia(Duration.ofMinutes(1));
        LocalDateTime medianoche = ahora.toLocalDate().atStartOfDay();
        LocalDateTime haceMediaHora = ahora.minusMinutes(30).truncatedTo(ChronoUnit.MINUTES);
        LocalDateTime inicio = haceMediaHora.isBefore(medianoche) ? medianoche : haceMediaHora;
        DiaEvento enCurso = crearDiaDesde(inicio, Duration.between(inicio, ahora.plusHours(2).truncatedTo(ChronoUnit.MINUTES)));
        assertThat(enCurso.inicioEn(zona)).isBeforeOrEqualTo(reloj.instant());
        assertThat(enCurso.finEn(zona)).isAfter(reloj.instant());
        UUID ana = inscritaSinEntrada(enCurso);

        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        // Ya empezó: la entrada (para pasar la puerta) y dónde es, sí; un «falta poco» o «es mañana», no.
        assertThat(despacharHasta(reloj.instant())).containsExactlyInAnyOrder("entrada_evento", "ubicacion_evento");
        assertThat(programados(ana)).noneMatch(p -> p.startsWith("recordatorio_evento"));
    }

    // ------------------------------------------------------------------ evento de pago

    @Test
    void dePagoSinPagarNoRecibeNadaDelDiaAunqueSeRecuerdeAQuienNoConfirmo() throws Exception {
        recordarSinConfirmar();
        LocalDate fecha = LocalDate.now(zona).plusDays(3);
        crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir(true);

        List<String> todo = new ArrayList<>(despacharHasta(reloj.instant()));
        todo.addAll(despacharHasta(en(fecha, 23, 0)));

        // Sin pago no hay entrada (R0) y sin entrada no hay recordatorios: solo la confirmación del registro.
        assertThat(todo).containsExactly("confirmacion_inscripcion");
        assertThat(programados(ana)).noneMatch(p -> p.startsWith("recordatorio_evento") || p.startsWith("entrada_evento"));
    }

    @Test
    void dePagoAlPagarRecibeCadaMensajeASuHora() throws Exception {
        LocalDate fecha = LocalDate.now(zona).plusDays(3);
        crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir(true);
        assertThat(despacharHasta(reloj.instant())).containsExactly("confirmacion_inscripcion");

        pagar("PAGO-1");

        // Pagar confirma: igual que quien confirma en un evento gratuito (el de −24 h se suprime, ya confirmó).
        assertThat(despacharHasta(en(fecha.minusDays(1), 18, 0))).containsExactly("entrada_evento");
        assertThat(despacharHasta(en(fecha, 16, 0))).containsExactlyInAnyOrder("recordatorio_evento", "ubicacion_evento");
        assertThat(despacharHasta(en(fecha, 23, 0))).containsExactly("encuesta_post_evento");
        assertThat(pendientes(ana)).isEmpty();
    }

    @Test
    void dePagoUnPagoQueLlegaDespuesDelEventoNoMandaNada() throws Exception {
        recordarSinConfirmar();
        DiaEvento ayer = crearDia(evento, LocalDate.now(zona).minusDays(1), LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscritaSinEntrada(ayer);
        jdbc.sql("update crm.asistente set requiere_pago = true where id = ?").param(ana).update();

        pagar("PAGO-2");

        // La entrada existe (el pago es real), pero de un día que ya fue no sale ni entrada, ni recordatorio, ni encuesta.
        assertThat(despacharHasta(reloj.instant())).isEmpty();
        assertThat(pendientes(ana)).isEmpty();
    }

    // ------------------------------------------------------------------ utilidades

    private void pagar(String transaccion) throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "hottok-de-prueba")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"id":"aviso-%s","creation_date":1791900000000,"event":"PURCHASE_APPROVED","version":"2.0.0",
                                 "data":{"product":{"id":4512345,"name":"Taller"},
                                   "buyer":{"email":null,"name":"Ana Quispe","checkout_phone":"987000333","checkout_phone_code":"51"},
                                   "purchase":{"transaction":"%s","status":"APPROVED",
                                     "price":{"value":30.0,"currency_value":"PEN"},"origin":{"src":"evento-gratis"}}}}"""
                                .formatted(transaccion, transaccion)))
                .andExpect(status().isOk());
    }

    /** Inscrita y con consentimiento, como quien vino de la landing, pero sin pasar por el intake (que cierra el registro). */
    private UUID inscritaSinEntrada(DiaEvento dia) {
        UUID id = asistentes.save(com.renaser.crm.renaser_crm.attendee.Asistente.registrar(evento.getId(), "Ana Quispe",
                TELEFONO, null, reloj.instant())).getId();
        consentimientos.save(new com.renaser.crm.renaser_crm.consent.Consentimiento(id, true, "v1", "Acepto", null,
                com.renaser.crm.renaser_crm.shared.dto.CanalOrigen.LANDING, reloj.instant()));
        estados.asegurarInscripcion(id, dia.getId());
        return id;
    }

    private void recordarSinConfirmar() {
        jdbc.sql("update crm.evento set recordar_sin_confirmar = true where id = ?").param(evento.getId()).update();
    }

    /** «plantilla:offset» de todo lo que tiene en la agenda, en orden, para comparar sin depender de ids. */
    private List<String> programados(UUID asistente) {
        return jdbc.sql("select plantilla || ':' || offset_min from crm.envio_programado where asistente_id = ?"
                        + " order by plantilla, offset_min")
                .param(asistente).query(String.class).list();
    }

    private UUID inscribir() throws Exception {
        return inscribir(false);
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

    /** Ahora, en la hora local del evento: una sola lectura del reloj para la fecha y la hora. */
    private LocalDateTime ahoraEnLaZona() {
        return LocalDateTime.ofInstant(reloj.instant(), zona);
    }

    /**
     * Ahora, con al menos {@code margen} antes de que termine el día. En los últimos instantes del día ningún día del
     * evento puede seguir en curso (no cruza la medianoche), así que se espera al día siguiente en vez de omitir.
     */
    private LocalDateTime ahoraConMargenEnElDia(Duration margen) throws InterruptedException {
        LocalDateTime ahora = ahoraEnLaZona();
        LocalDateTime finDelDia = ahora.toLocalDate().atTime(ULTIMO_SEGUNDO);
        if (Duration.between(ahora, finDelDia).compareTo(margen) < 0) {
            Thread.sleep(Duration.between(ahora, finDelDia).plusSeconds(2));
            ahora = ahoraEnLaZona();
        }
        return ahora;
    }

    /** Un día que empieza en {@code inicio} y dura {@code duracion}, sin pasar de las 23:59:59 de esa fecha. */
    private DiaEvento crearDiaDesde(LocalDateTime inicio, Duration duracion) {
        LocalDateTime fin = inicio.plus(duracion);
        LocalTime hasta = fin.toLocalDate().equals(inicio.toLocalDate()) ? fin.toLocalTime() : ULTIMO_SEGUNDO;
        return crearDia(evento, inicio.toLocalDate(), inicio.toLocalTime(), hasta);
    }

    private Instant en(LocalDate fecha, int hora, int minuto) {
        return fecha.atTime(hora, minuto).atZone(zona).toInstant();
    }

    private String estadoDe(UUID asistente, String plantilla, int offsetMin) {
        return jdbc.sql("select estado from crm.envio_programado where asistente_id = ? and plantilla = ? and offset_min = ?")
                .params(asistente, plantilla, offsetMin).query(String.class).single();
    }

    private List<String> pendientes(UUID asistente) {
        return jdbc.sql("select plantilla from crm.envio_programado where asistente_id = ? and estado = 'PENDIENTE'")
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
}
