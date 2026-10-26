package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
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

    @Autowired private AsistenteRepository asistentes;
    @Autowired private AsistenteService estados;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;
    @Autowired private EnvioWorker worker;
    @Autowired private WhatsAppGateway gateway;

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
    void quienSeInscribeYNoConfirmaRecibeLaEntradaPeroNingunRecordatorio() throws Exception {
        LocalDate fecha = LocalDate.now(zona).plusDays(3);
        crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        UUID ana = inscribir();

        List<String> todo = new ArrayList<>(despacharHasta(reloj.instant()));
        todo.addAll(despacharHasta(en(fecha, 23, 0)));

        // Hallazgo: los recordatorios, la ubicación y la encuesta se programan al CONFIRMAR, no al inscribirse.
        assertThat(todo).containsExactly("confirmacion_inscripcion", "entrada_evento");
        assertThat(pendientes(ana)).isEmpty();
    }

    @Test
    void quienSeInscribeTresHorasAntesRecibeLoVencidoEnElMomento() throws Exception {
        Instant ahora = reloj.instant();
        LocalDate hoy = LocalDate.now(zona);
        LocalTime inicio = LocalTime.now(zona).plusHours(3).withSecond(0).withNano(0);
        org.junit.jupiter.api.Assumptions.assumeTrue(inicio.isAfter(LocalTime.now(zona)),
                "el evento de hoy tiene que caer antes de medianoche");
        crearDia(evento, hoy, inicio, inicio.plusHours(1).isAfter(inicio) ? inicio.plusHours(1) : LocalTime.MAX);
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

    // ------------------------------------------------------------------ utilidades

    private UUID inscribir() throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"evento-gratis","nombre":"Ana Quispe","telefono":"%s",
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(TELEFONO)))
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
