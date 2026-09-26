package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * {@code DELETE /api/asistentes/{id}}: el registro de prueba desaparece con todo lo suyo, lo de la
 * persona (su conversación) se queda, y la auditoría dice quién lo borró.
 */
class EliminarAsistenteIT extends PruebaDeIntegracion {

    private static final String PRUEBA = "+51999888777";
    private static final String REAL = "+51999888778";

    @Autowired
    private AsistenteRepository asistentes;

    @Test
    void borraLaInscripcionConSusEntradasEscaneosYEnviosYDejaLaConversacion() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        UUID prueba = inscribir(PRUEBA);
        UUID real = inscribir(REAL);
        entrarAMano(prueba, dia);
        UUID conversacion = conversacionDe(PRUEBA, prueba);
        // Lo que dejó el registro, para no dar por buena una prueba que no borra nada.
        assertThat(filas("ticket_checkin", prueba)).isPositive();
        assertThat(filas("escaneo", prueba)).isPositive();
        assertThat(filas("consentimiento", prueba)).isPositive();

        mvc.perform(delete("/api/asistentes/{id}", prueba).param("staffUsuario", "Andy"))
                .andExpect(status().isNoContent());

        assertThat(asistentes.findById(prueba)).isEmpty();
        for (String tabla : new String[] {"inscripcion_dia", "ticket_checkin", "escaneo",
                "consentimiento", "envio_programado"}) {
            assertThat(filas(tabla, prueba)).as(tabla).isZero();
        }
        // La conversación sigue (es del teléfono), solo sin enlace al registro borrado.
        assertThat(jdbc.sql("select count(*) from crm.conversacion where id = ? and asistente_id is null")
                .param(conversacion).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("""
                        select actor from crm.auditoria
                        where accion = 'ASISTENTE_ELIMINADO' and entidad_id = ?""")
                .param(prueba).query(String.class).single()).isEqualTo("consola:Andy");
        // El de al lado no se toca.
        assertThat(asistentes.findById(real)).isPresent();
        assertThat(filas("ticket_checkin", real)).isPositive();
    }

    @Test
    void sinQuienLoPideNoSeBorraNada() throws Exception {
        crearDiaFuturo(crearEvento("congreso", 15, 4));
        UUID prueba = inscribir(PRUEBA);

        mvc.perform(delete("/api/asistentes/{id}", prueba)).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/asistentes/{id}", prueba).param("staffUsuario", "  "))
                .andExpect(status().isBadRequest());

        assertThat(asistentes.findById(prueba)).isPresent();
    }

    @Test
    void unoQueNoExisteEs404() throws Exception {
        mvc.perform(delete("/api/asistentes/{id}", UUID.randomUUID()).param("staffUsuario", "Andy"))
                .andExpect(status().isNotFound());
    }

    private UUID inscribir(String telefono) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"congreso","nombre":"Prueba","telefono":"%s",
                         "consentimiento":{"aceptado":true,"textoVersion":"v1","textoAceptado":"Acepto",
                                           "canalOrigen":"LANDING"}}""".formatted(telefono)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(telefono).getFirst().getId();
    }

    private void entrarAMano(UUID asistenteId, DiaEvento dia) throws Exception {
        mvc.perform(post("/api/checkin/manual").contentType(MediaType.APPLICATION_JSON).content("""
                        {"asistenteId":"%s","diaEventoId":"%s","motivo":"prueba de puerta",
                         "staffUsuario":"Andy"}""".formatted(asistenteId, dia.getId())))
                .andExpect(status().isOk());
    }

    private UUID conversacionDe(String telefono, UUID asistenteId) {
        UUID id = UUID.randomUUID();
        Instant ahora = Instant.now();
        jdbc.sql("""
                        insert into crm.conversacion (id, telefono_normalizado, asistente_id, creado_en, actualizado_en)
                        values (?, ?, ?, ?, ?)""")
                .params(id, telefono, asistenteId, Timestamp.from(ahora), Timestamp.from(ahora))
                .update();
        return id;
    }

    private long filas(String tabla, UUID asistenteId) {
        return jdbc.sql("select count(*) from crm." + tabla + " where asistente_id = ?")
                .param(asistenteId).query(Long.class).single();
    }
}
