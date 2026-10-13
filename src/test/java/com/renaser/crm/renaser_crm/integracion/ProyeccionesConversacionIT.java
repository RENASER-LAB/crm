package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** T036: proyección auditada e idempotente; el CRM no gana un segundo dueño del chat ni de la ficha. */
class ProyeccionesConversacionIT extends BaseConversacionUS4 {

    @BeforeEach
    void prepararEvento() {
        eventos.save(new Evento(EVENTO, "us4-proyecciones", "Evento ficticio", "Local",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
    }

    ObjectNode comun(String telefono) {
        ObjectNode d = json.createObjectNode();
        d.put("account_id", CUENTA.toString());
        d.put("conversation_id", CONVERSACION.toString());
        d.put("interlocutor", telefono);
        return d;
    }

    ObjectNode nota(UUID id, long version, String texto) {
        return sobre("proyeccion.actualizada", "nota", id, version, comun("51999999061").put("texto", texto));
    }

    JsonNode proyectar(ObjectNode n) throws Exception {
        return json.readTree(enviar("/proyecciones", n, TOKEN).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    long filas(String tabla) {
        return jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single();
    }

    @Test
    void notaIdempotenteAuditadaYOrdenadaPorVersion() throws Exception {
        UUID id = Uuid7.nuevo();
        ObjectNode v1 = nota(id, 1, "Pidió que la llamen por la tarde");
        JsonNode r1 = proyectar(v1);
        assertThat(r1.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(r1.path("revision").asLong()).isEqualTo(1);
        assertThat(r1.propertyNames()).containsOnly("event_id", "estado", "revision");
        for (int i = 0; i < 20; i++) assertThat(proyectar(v1)).isEqualTo(r1);
        ObjectNode alterado = v1.deepCopy();
        ((ObjectNode) alterado.path("payload")).put("texto", "Otra cosa");
        enviar("/proyecciones", rehash(alterado), TOKEN).andExpect(status().isConflict());

        JsonNode r2 = proyectar(nota(id, 2, "Prefiere la sede de Cusco"));
        assertThat(r2.path("revision").asLong()).isEqualTo(2);
        JsonNode viejo = proyectar(nota(id, 1, "Pidió que la llamen por la tarde"));
        assertThat(viejo.path("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(viejo.path("reason").asString()).isEqualTo("version_antigua");
        JsonNode eco = proyectar(nota(id, 2, "Prefiere la sede de Cusco"));
        assertThat(eco.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(eco.path("reason").asString()).isEqualTo("ya_aplicada");
        JsonNode distinto = proyectar(nota(id, 2, "Otro texto con la misma versión"));
        assertThat(distinto.path("estado").asString()).isEqualTo("CONFLICTO");
        assertThat(jdbc.sql("select datos_json from crm.conversacion_proyeccion").query(String.class).single())
                .contains("Prefiere la sede de Cusco");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'CONVERSACION_PROYECCION'")
                .query(Long.class).single()).isEqualTo(5);
        // Notas del equipo y chat heredado intactos: la proyección no es un segundo dueño.
        assertThat(filas("contacto_nota")).isZero();
        assertThat(filas("conversacion")).isZero();
        assertThat(filas("mensaje")).isZero();
    }

    @Test
    void cadaTipoDeEntidadSeProyectaYSePuedeRetirar() throws Exception {
        ObjectNode conversacion = comun("51999999062").put("atencion", "PENDIENTE_HUMANO").put("resumen", "Pregunta por becas");
        conversacion.put("ultimo_entrante_en", Instant.now().toString());
        assertThat(proyectar(sobre("proyeccion.actualizada", "conversacion", CONVERSACION, 3, conversacion))
                .path("estado").asString()).isEqualTo("APLICADO");
        ObjectNode tarea = comun("51999999062").put("estado", "ASIGNADA").put("descripcion", "Llamar mañana")
                .put("source_operation_id", Uuid7.nuevo().toString()).put("responsable", "ana");
        tarea.put("vence_en", Instant.now().plusSeconds(86400).toString());
        UUID tareaId = Uuid7.nuevo();
        assertThat(proyectar(sobre("proyeccion.actualizada", "tarea", tareaId, 1, tarea)).path("estado").asString()).isEqualTo("APLICADO");
        UUID etiqueta = Uuid7.nuevo();
        assertThat(proyectar(sobre("proyeccion.actualizada", "etiqueta", etiqueta, 1, comun("51999999062").put("etiqueta", "beca")))
                .path("estado").asString()).isEqualTo("APLICADO");
        ObjectNode senal = comun("51999999062").put("nivel", "ALTO").put("evidencia", "Quiero inscribirme ya")
                .put("evento_id", EVENTO.toString());
        assertThat(proyectar(sobre("proyeccion.actualizada", "senal_interes", Uuid7.nuevo(), 1, senal))
                .path("estado").asString()).isEqualTo("APLICADO");
        JsonNode retirada = proyectar(sobre("proyeccion.retirada", "etiqueta", etiqueta, 2, comun("51999999062")));
        assertThat(retirada.path("revision").asLong()).isEqualTo(2);
        assertThat(jdbc.sql("select retirada from crm.conversacion_proyeccion where entity_id = ?").param(etiqueta)
                .query(Boolean.class).single()).isTrue();
        // El interés comercial y las etiquetas del equipo siguen siendo del CRM.
        assertThat(filas("interesado")).isZero();
        assertThat(filas("contacto_etiqueta")).isZero();
        assertThat(filas("conversacion_proyeccion")).isEqualTo(4);
    }

    @Test
    void camposDelCrmEventoAjenoYOtroSujetoNoSeAceptan() throws Exception {
        ObjectNode ficha = comun("51999999063").put("texto", "nota").put("nombre", "Rosa");
        enviar("/proyecciones", sobre("proyeccion.actualizada", "nota", Uuid7.nuevo(), 1, ficha), TOKEN)
                .andExpect(status().isUnprocessableEntity());
        ObjectNode temperatura = comun("51999999063").put("nivel", "ALTO").put("evidencia", "x").put("temperatura", "CALIENTE");
        enviar("/proyecciones", sobre("proyeccion.actualizada", "senal_interes", Uuid7.nuevo(), 1, temperatura), TOKEN)
                .andExpect(status().isUnprocessableEntity());
        ObjectNode ajeno = comun("51999999063").put("nivel", "ALTO").put("evidencia", "x").put("evento_id", UUID.randomUUID().toString());
        enviar("/proyecciones", sobre("proyeccion.actualizada", "senal_interes", Uuid7.nuevo(), 1, ajeno), TOKEN)
                .andExpect(status().isForbidden());
        enviar("/proyecciones", sobre("proyeccion.actualizada", "ficha", Uuid7.nuevo(), 1, comun("51999999063")), TOKEN)
                .andExpect(status().isUnprocessableEntity());
        ObjectNode ok = nota(Uuid7.nuevo(), 1, "hola");
        enviar("/proyecciones", ok, TOKEN_LECTURA).andExpect(status().isForbidden());
        enviar("/proyecciones", ok, null).andExpect(status().isUnauthorized());
        assertThat(filas("conversacion_proyeccion")).isZero();
        assertThat(filas("conversacion_proyeccion_evento")).isZero();

        UUID id = Uuid7.nuevo();
        proyectar(nota(id, 1, "primera"));
        ObjectNode otro = sobre("proyeccion.actualizada", "nota", id, 2, comun("51999999064").put("texto", "secuestro"));
        assertThat(proyectar(otro).path("reason").asString()).isEqualTo("entidad_de_otro_sujeto");
    }

    @Test
    void falloAlGuardarElResultadoRevierteLaProyeccion() throws Exception {
        ObjectNode n = nota(Uuid7.nuevo(), 1, "nota");
        jdbc.sql("alter table crm.conversacion_proyeccion_evento add constraint fallo_proyeccion check (event_id <> '"
                + n.path("event_id").asString() + "')").update();
        try {
            enviar("/proyecciones", n, TOKEN).andExpect(status().isServiceUnavailable());
            assertThat(filas("conversacion_proyeccion")).isZero();
        } finally {
            jdbc.sql("alter table crm.conversacion_proyeccion_evento drop constraint fallo_proyeccion").update();
        }
        assertThat(proyectar(n).path("estado").asString()).isEqualTo("APLICADO");
    }
}
