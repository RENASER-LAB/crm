package com.renaser.crm.renaser_crm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** «Solo pendientes» en Conversaciones: las que necesitan a una persona, y nada más. */
class ConversacionesPendientesIT extends PruebaDeIntegracion {

    @Test
    void soloPendientesDejaLasQueNecesitanAUnaPersona() throws Exception {
        Instant hace = reloj.instant().minusSeconds(600);
        UUID sinContestar = conversacion("+51900000001", hace);
        mensaje(sinContestar, "ENTRANTE", "¿a qué hora abren?", null, hace);

        UUID contestada = conversacion("+51900000002", hace);
        mensaje(contestada, "ENTRANTE", "¿dónde es?", null, hace);
        mensaje(contestada, "SALIENTE", "En el hotel", "DELIVERED", hace.plusSeconds(5));

        UUID vieja = conversacion("+51900000003", reloj.instant().minusSeconds(3 * 24 * 3600));
        mensaje(vieja, "ENTRANTE", "hola", null, reloj.instant().minusSeconds(3 * 24 * 3600));

        mvc.perform(get("/api/conversaciones").param("pendientes", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(sinContestar.toString()))
                .andExpect(jsonPath("$.items[0].atencion").value("RESPONDER"));

        mvc.perform(get("/api/conversaciones"))
                .andExpect(jsonPath("$.total").value(3));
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
