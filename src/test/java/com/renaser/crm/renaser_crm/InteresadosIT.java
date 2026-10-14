package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.Interesado;
import com.renaser.crm.renaser_crm.attendee.InteresadoRepository;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Los interesados en la base: cómo se anotan, que la temperatura solo sube, que se convierten al
 * inscribirse, que se olvidan al descartarlos o con una baja, y lo que ve la consola.
 *
 * <p>Antes se anotaban conversando con la inscripción por chat del bot de Spring, que se quitó. Hoy los
 * anota el bot de conversación por {@link InteresadosSink} y la inscripción llega por el intake con
 * canal WhatsApp: eso es lo que se ejercita aquí.
 */
class InteresadosIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51911222333";

    @Autowired
    private InteresadosSink sink;

    @Autowired
    private InteresadoRepository interesados;

    @Autowired
    private IntakeService intake;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ApplicationEventPublisher publicador;

    private Evento evento;

    @BeforeEach
    void evento() {
        evento = crearEvento("alto-rendimiento-26", 15, 4);
        evento.permitirInscripcionPorWhatsApp(true);
        evento = eventos.save(evento);
        crearDiaFuturo(evento);
    }

    @Test
    @DisplayName("tibio al empezar, caliente con el nombre, y al inscribirse por WhatsApp queda convertido")
    void inscripcionPorWhatsAppDejaRastro() {
        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS, Temperatura.TIBIO);
        assertThat(delEvento().getTemperatura()).isEqualTo(Temperatura.TIBIO);
        assertThat(delEvento().getOrigen()).isEqualTo(InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS);

        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS, Temperatura.CALIENTE,
                "María Pérez");
        assertThat(delEvento().getTemperatura()).isEqualTo(Temperatura.CALIENTE);
        assertThat(delEvento().getNombre()).isEqualTo("María Pérez");
        assertThat(delEvento().getConvertidoEn()).isNull();

        inscribirPorWhatsApp("María Pérez");

        Asistente maria = asistentes.findByTelefonoNormalizadoAndEventoId(TELEFONO, evento.getId()).orElseThrow();
        Interesado convertido = delEvento();
        assertThat(convertido.getConvertidoEn()).isNotNull();
        assertThat(convertido.getAsistenteId()).isEqualTo(maria.getId());
        assertThat(interesados.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("descartarlo (dijo NO a que guardemos sus datos) borra lo anotado")
    void unNoBorraAlInteresado() {
        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS, Temperatura.CALIENTE,
                "Luis Rojas");
        sink.descartar(TELEFONO, evento.getId());

        assertThat(interesados.count()).isZero();
    }

    @Test
    @DisplayName("una fila por telefono y evento; la temperatura no baja y el ultimo contacto avanza")
    void idempotenteYSoloSube() {
        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.CALIENTE);
        Interesado antes = delEvento();
        sink.registrar("911 222 333", evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.FRIO);

        Interesado despues = delEvento();
        assertThat(interesados.count()).isEqualTo(1);
        assertThat(despues.getTemperatura()).isEqualTo(Temperatura.CALIENTE);
        assertThat(despues.getUltimoContacto()).isAfterOrEqualTo(antes.getUltimoContacto());

        // Sin evento es otra fila (y solo una, aunque escriba dos veces).
        sink.registrar(TELEFONO, null, InteresadosSink.ORIGEN_CONSULTA, Temperatura.FRIO);
        sink.registrar(TELEFONO, null, InteresadosSink.ORIGEN_CONSULTA, Temperatura.FRIO);
        assertThat(interesados.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("quien ya es asistente no se anota, ni con evento ni sin el")
    void unAsistenteNoEsInteresado() {
        asistentes.save(Asistente.registrar(evento.getId(), "Ana Quispe", TELEFONO, null, reloj.instant()));

        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO);
        sink.registrar(TELEFONO, null, InteresadosSink.ORIGEN_CONSULTA, Temperatura.FRIO);

        assertThat(interesados.count()).isZero();
    }

    @Test
    @DisplayName("la baja borra lo anotado, y un telefono suprimido no se vuelve a anotar")
    void bajaYSupresion() {
        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO);
        publicador.publishEvent(new AsistenteSolicitoBaja(TELEFONO));
        assertThat(interesados.count()).isZero();

        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO);
        assertThat(interesados.count()).isZero();
    }

    @Test
    @DisplayName("un telefono invalido se ignora sin lanzar")
    void telefonoInvalido() {
        sink.registrar("abc", evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO);
        sink.descartar(null, null);
        assertThat(interesados.count()).isZero();
    }

    @Test
    @DisplayName("la consola: telefono enmascarado, filtros, conteos por temperatura y su conversacion")
    void listaDeLaConsola() throws Exception {
        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_MENU, Temperatura.TIBIO);
        sink.registrar("+51900000002", null, InteresadosSink.ORIGEN_CONSULTA, Temperatura.FRIO);
        sink.registrar("+51900000003", evento.getId(), InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS,
                Temperatura.CALIENTE, "Rosa Díaz");
        UUID conversacion = conversacion(TELEFONO);

        mvc.perform(get("/api/admin/interesados"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.conteos.FRIO").value(1))
                .andExpect(jsonPath("$.conteos.TIBIO").value(1))
                .andExpect(jsonPath("$.conteos.CALIENTE").value(1));

        mvc.perform(get("/api/admin/interesados").param("eventoId", evento.getId().toString())
                        .param("temperatura", "tibio"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].telefono").value(org.hamcrest.Matchers.not(TELEFONO)))
                .andExpect(jsonPath("$.items[0].telefono").value(org.hamcrest.Matchers.containsString("333")))
                .andExpect(jsonPath("$.items[0].evento").value("Evento alto-rendimiento-26"))
                .andExpect(jsonPath("$.items[0].conversacionId").value(conversacion.toString()))
                // Los conteos no se filtran por temperatura: los chips siguen diciendo cuántos hay.
                .andExpect(jsonPath("$.conteos.CALIENTE").value(1))
                .andExpect(jsonPath("$.conteos.FRIO").value(0));

        mvc.perform(get("/api/admin/interesados").param("temperatura", "HIRVIENDO"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("los convertidos salen solo si se piden")
    void convertidosSoloSiSePiden() throws Exception {
        sink.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS, Temperatura.CALIENTE,
                "María Pérez");
        inscribirPorWhatsApp("María Pérez");

        mvc.perform(get("/api/admin/interesados")).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/interesados").param("soloSinConvertir", "false"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].convertidoEn").isNotEmpty())
                .andExpect(jsonPath("$.items[0].nombre").value("María Pérez"));
    }

    /** Lo que hace el bot de conversación al aceptar la persona: el intake con canal WhatsApp. */
    private void inscribirPorWhatsApp(String nombre) {
        var dia = dias.findByEventoIdOrderByFechaAsc(evento.getId()).getFirst();
        intake.registrar(new SolicitudIntake(evento.getSlug(), nombre, TELEFONO, null, List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo", null, CanalOrigen.WHATSAPP),
                null, null));
    }

    private Interesado delEvento() {
        return interesados.findByTelefonoNormalizado(TELEFONO).stream()
                .filter(i -> evento.getId().equals(i.getEventoId()))
                .findFirst().orElseThrow();
    }

    private UUID conversacion(String telefono) {
        UUID id = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, ultimo_entrante_en, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, ?)")
                .param(id).param(telefono).param(ahora).param(ahora).param(ahora).update();
        return id;
    }
}
