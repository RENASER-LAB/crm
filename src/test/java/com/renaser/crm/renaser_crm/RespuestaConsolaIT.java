package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.consent.SupresionGlobal;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.Auditoria;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Contestar desde /conversaciones de punta a punta en H2: el POST pasa por el gate de verdad, el
 * canal fake, el outbox y el historial, y la lista deja de pedir que alguien responda.
 *
 * <p>El {@code FakeChannelPolicy} de dev dice que la ventana siempre está abierta; aquí se cambia
 * por uno que la calcula desde {@code ultimo_entrante_en}, que es la definición de Meta, para poder
 * probar el rechazo con la ventana cerrada.
 */
@Import(RespuestaConsolaIT.VentanaReal.class)
class RespuestaConsolaIT extends PruebaDeIntegracion {

    @TestConfiguration
    static class VentanaReal {
        @Bean
        @Primary
        ChannelPolicy ventanaPorUltimoEntrante(JdbcClient jdbc) {
            return new ChannelPolicy() {
                @Override
                public boolean ventanaAbierta(UUID conversacionId) {
                    return jdbc.sql("select ultimo_entrante_en from crm.conversacion where id = ?")
                            .param(conversacionId).query(Timestamp.class).optional()
                            .map(t -> t.toInstant().plus(Duration.ofHours(24)).isAfter(Instant.now()))
                            .orElse(false);
                }

                @Override
                public boolean ventanaAbiertaPorTelefono(String telefonoE164) {
                    return false;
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

    @Autowired
    private SupresionGlobalRepository supresiones;

    @Autowired
    private AuditoriaRepository auditorias;

    @Value("${renaser.agente.texto-fallback}")
    private String textoFallback;

    @Test
    void contestaDentroDeLaVentanaYQuedaEnElHiloYEnAuditoria() throws Exception {
        Instant hace = reloj.instant().minusSeconds(600);
        UUID id = conversacion("+51900000011", hace);
        mensaje(id, "ENTRANTE", "¿a qué hora abren?", null, hace);

        responder(id, "Abrimos a las 9 😊")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ENVIADO"))
                .andExpect(jsonPath("$.motivo").doesNotExist());

        Map<String, Object> saliente = jdbc.sql("select texto, estado from crm.mensaje"
                        + " where direccion = 'SALIENTE'").query().singleRow();
        assertThat(saliente.get("texto")).isEqualTo("Abrimos a las 9 😊");
        assertThat(saliente.get("estado")).isEqualTo("ACEPTADO");
        assertThat(jdbc.sql("select origen from crm.whatsapp_outbox").query(String.class).single())
                .isEqualTo("CONSOLA");

        List<Auditoria> filas = delConsola();
        assertThat(filas).singleElement().satisfies(a -> {
            assertThat(a.getActor()).isEqualTo("consola");
            assertThat(a.getEntidad()).isEqualTo("CONVERSACION");
            assertThat(a.getEntidadId()).isEqualTo(id);
            assertThat(a.getMotivo()).isEqualTo("ENVIADO");
        });
    }

    /** Un interesado que todavía no es asistente también puede recibir una respuesta humana. */
    @Test
    void leContestaAQuienNoEsAsistente() throws Exception {
        Instant hace = reloj.instant().minusSeconds(60);
        UUID id = conversacion("+51900000012", hace);
        mensaje(id, "ENTRANTE", "hola, quiero info", null, hace);

        responder(id, "¡Hola! Te cuento").andExpect(jsonPath("$.estado").value("ENVIADO"));
    }

    @Test
    void conLaVentanaCerradaSeRechazaConUnMotivoQueSeEntiende() throws Exception {
        Instant hace = reloj.instant().minus(Duration.ofDays(3));
        UUID id = conversacion("+51900000013", hace);
        mensaje(id, "ENTRANTE", "hola", null, hace);

        responder(id, "¿Sigues ahí?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.motivo").value(
                        "Pasaron más de 24 h desde su último mensaje: por WhatsApp solo se le puede "
                                + "escribir con una plantilla aprobada."));

        assertThat(jdbc.sql("select estado from crm.mensaje where direccion = 'SALIENTE'")
                .query(String.class).single()).isEqualTo("RECHAZADO");
        assertThat(delConsola()).singleElement()
                .satisfies(a -> assertThat(a.getMotivo()).isEqualTo("RECHAZADO"));
    }

    @Test
    void laBajaGanaAunqueEscribaUnaPersona() throws Exception {
        Instant hace = reloj.instant().minusSeconds(60);
        UUID id = conversacion("+51900000014", hace);
        mensaje(id, "ENTRANTE", "BAJA", null, hace);
        supresiones.save(new SupresionGlobal("+51900000014", "SOLICITUD_USUARIO", "WHATSAPP", reloj.instant()));

        responder(id, "¿Seguro?")
                .andExpect(jsonPath("$.estado").value("SUPRIMIDO"))
                .andExpect(jsonPath("$.motivo").value(
                        "Esta persona pidió no recibir más mensajes. No se le envió nada."));
    }

    /**
     * El bot dijo «le pasamos tu mensaje al equipo» y la conversación quedó marcada. Cuando una
     * persona contesta, la promesa está cumplida y la marca se va.
     */
    @Test
    void responderApagaElPasadoAlEquipo() throws Exception {
        Instant hace = reloj.instant().minusSeconds(600);
        UUID id = conversacion("+51900000015", hace);
        mensaje(id, "ENTRANTE", "tengo un problema con mi pago", null, hace);
        mensaje(id, "SALIENTE", textoFallback, "DELIVERED", hace.plusSeconds(3));

        mvc.perform(get("/api/conversaciones"))
                .andExpect(jsonPath("$.items[0].atencion").value("PASADO_AL_EQUIPO"));

        responder(id, "Hola, soy Rosa. Te llamo en 5 minutos 📞")
                .andExpect(jsonPath("$.estado").value("ENVIADO"));

        mvc.perform(get("/api/conversaciones"))
                .andExpect(jsonPath("$.items[0].atencion").doesNotExist());
        mvc.perform(get("/api/conversaciones").param("pendientes", "true"))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void validaElTextoYLaConversacion() throws Exception {
        UUID id = conversacion("+51900000016", reloj.instant());

        responder(id, "   ").andExpect(status().isBadRequest());
        responder(id, "a".repeat(4097)).andExpect(status().isBadRequest());
        responder(UUID.randomUUID(), "hola").andExpect(status().isNotFound());
        assertThat(delConsola()).isEmpty();
    }

    // ------------------------------------------------------------------ apoyo

    private org.springframework.test.web.servlet.ResultActions responder(UUID id, String texto) throws Exception {
        String cuerpo = "{\"texto\":\"" + texto + "\"}";
        return mvc.perform(post("/api/conversaciones/{id}/mensajes", id)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private List<Auditoria> delConsola() {
        return auditorias.findAll().stream()
                .filter(a -> Acciones.MENSAJE_CONSOLA.equals(a.getAccion()))
                .toList();
    }

    private UUID conversacion(String telefono, Instant ultimoEntrante) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, ultimo_entrante_en, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, ?)")
                .param(id).param(telefono).param(Timestamp.from(ultimoEntrante))
                .param(Timestamp.from(ultimoEntrante)).param(Timestamp.from(ultimoEntrante)).update();
        return id;
    }

    private void mensaje(UUID conversacion, String direccion, String texto, String estado, Instant en) {
        jdbc.sql("insert into crm.mensaje (id, conversacion_id, direccion, tipo, texto, estado, creado_en)"
                        + " values (?, ?, ?, 'TEXTO', ?, ?, ?)")
                .param(UUID.randomUUID()).param(conversacion).param(direccion).param(texto).param(estado)
                .param(Timestamp.from(en)).update();
    }
}
