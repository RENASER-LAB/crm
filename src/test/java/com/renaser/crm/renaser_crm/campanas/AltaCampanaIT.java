package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/**
 * El alta en una pantalla (specs/011, historia 2, T030): evento + campaña + primera landing en un paso,
 * idempotente, con los valores de siempre y los errores por campo en llano.
 */
class AltaCampanaIT extends PruebaDeCampanas {

    /** La consola no manda los nulos: ausente o null es lo mismo. */
    static boolean sinValor(JsonNode nodo, String campo) {
        return nodo.get(campo) == null || nodo.get(campo).isNull();
    }

    private LocalDate enDias(int n) {
        return LocalDate.now(zona).plusDays(n);
    }

    private ResultActions alta(UUID clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/admin/altas").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private String nueva(String nombre, LocalDate fecha, String extraCampana) {
        return """
                {"evento":{"nombre":"%s","quienDirige":"Ana Torres"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","direccion":"Calle Bolívar 105"%s},
                 "prepararConIA":false}""".formatted(nombre, fecha, extraCampana);
    }

    @Test
    @DisplayName("crea evento, campaña y primera landing en un paso, con los valores de siempre")
    void altaCompleta() throws Exception {
        JsonNode r = json(alta(UUID.randomUUID(), nueva("Alquimia para crear riqueza", enDias(10), ""))
                .andExpect(status().isCreated()));

        UUID eventoId = UUID.fromString(r.get("eventoId").asString());
        UUID campanaId = UUID.fromString(r.get("campanaId").asString());
        Evento evento = eventos.findById(eventoId).orElseThrow();
        assertThat(evento.getQuienDirige()).isEqualTo("Ana Torres");
        assertThat(evento.isPublicado()).isFalse();
        assertThat(evento.getSlug()).isEqualTo("alquimia-para-crear-riqueza");
        assertThat(evento.getTopeMensajesDia()).isEqualTo(8);
        assertThat(evento.getCierreRegistroMin()).isEqualTo(-180);

        JsonNode campana = leer("/api/admin/campanas/" + campanaId);
        assertThat(campana.get("nombre").asString()).startsWith("Arequipa · ");
        assertThat(campana.get("ciudad").asString()).isEqualTo("Arequipa");
        assertThat(campana.get("modalidad").asString()).isEqualTo("PRESENCIAL");
        assertThat(campana.get("acceso").asString()).isEqualTo("GRATIS");
        assertThat(sinValor(campana, "cupos")).isTrue();
        assertThat(campana.get("dias")).hasSize(1);
        assertThat(campana.get("dias").get(0).get("sede").asString()).isEqualTo("Hotel Libertador");
        assertThat(campana.get("variantes")).hasSize(1);
        assertThat(campana.get("variantes").get(0).get("nombre").asString()).isEqualTo("Landing 1");
        assertThat(campana.get("variantes").get(0).get("id").asString()).isEqualTo(r.get("varianteId").asString());
        assertThat(r.get("borradores")).isEmpty();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'ALTA_COMBINADA'").query(Long.class)
                .single()).isEqualTo(1L);
    }

    @Test
    @DisplayName("reintentar con la misma clave y el mismo cuerpo devuelve lo mismo sin duplicar; con otro cuerpo, 409")
    void idempotente() throws Exception {
        UUID clave = UUID.randomUUID();
        String cuerpo = nueva("Riqueza consciente", enDias(12), "");
        JsonNode primera = json(alta(clave, cuerpo).andExpect(status().isCreated()));
        JsonNode segunda = json(alta(clave, cuerpo).andExpect(status().isOk()));

        assertThat(segunda.get("campanaId")).isEqualTo(primera.get("campanaId"));
        assertThat(segunda.get("varianteId")).isEqualTo(primera.get("varianteId"));
        assertThat(eventos.count()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.campana").query(Long.class).single()).isEqualTo(1L);

        JsonNode otro = json(alta(clave, nueva("Otro nombre", enDias(12), "")).andExpect(status().isConflict()));
        assertThat(otro.get("codigo").asString()).isEqualTo("clave_reutilizada");
    }

    @Test
    @DisplayName("lo que no vale se dice junto a cada campo, en llano, y no se crea nada")
    void erroresPorCampo() throws Exception {
        String cuerpo = """
                {"evento":{"nombre":"Al"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"17:00"}],"ciudad":" ",
                            "sede":"Hotel","mapsUrl":"https://ejemplo.com/lugar","acceso":"PAGO","cupos":0},
                 "prepararConIA":false}""".formatted(enDias(-1));
        JsonNode r = json(alta(UUID.randomUUID(), cuerpo).andExpect(status().isUnprocessableContent()));

        JsonNode campos = r.get("campos");
        assertThat(campos.propertyNames()).contains("evento.nombre", "evento.quienDirige", "campana.dias.0.fecha",
                "campana.dias.0.fin", "campana.ciudad", "campana.mapsUrl", "campana.precio", "campana.enlacePago",
                "campana.cupos");
        assertThat(campos.get("campana.dias.0.fecha").asString()).contains("ya pasó");
        assertThat(campos.get("campana.mapsUrl").asString()).contains("Google Maps");
        campos.forEach(m -> assertThat(m.asString()).doesNotContain("slug", "variante", "PAGO", "null"));
        assertThat(eventos.count()).isZero();
    }

    @Test
    @DisplayName("otra campaña de un evento existente hereda nombre y quién dirige; un evento antiguo lo pide una vez")
    void eventoExistente() throws Exception {
        Evento antiguo = crearEvento("evento-antiguo", -180, 8);
        String sinQuien = """
                {"eventoId":"%s","campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],
                 "ciudad":"Cusco","sede":"Casa Andina"},"prepararConIA":false}""".formatted(antiguo.getId(), enDias(20));
        JsonNode falta = json(alta(UUID.randomUUID(), sinQuien).andExpect(status().isUnprocessableContent()));
        assertThat(falta.get("campos").get("evento.quienDirige").asString()).contains("una vez");

        String conQuien = """
                {"eventoId":"%s","evento":{"quienDirige":"Luis Pérez","quienDirigeRol":"Coach"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],
                 "ciudad":"Cusco","sede":"Casa Andina"},"prepararConIA":false}""".formatted(antiguo.getId(), enDias(20));
        JsonNode r = json(alta(UUID.randomUUID(), conQuien).andExpect(status().isCreated()));
        assertThat(r.get("eventoId").asString()).isEqualTo(antiguo.getId().toString());
        Evento despues = eventos.findById(antiguo.getId()).orElseThrow();
        assertThat(despues.getQuienDirige()).isEqualTo("Luis Pérez");
        assertThat(despues.getQuienDirigeRol()).isEqualTo("Coach");

        // Ya lo dice el evento: la siguiente campaña no lo pide.
        String otra = """
                {"eventoId":"%s","campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],
                 "ciudad":"Puno","sede":"Hotel Lago"},"prepararConIA":false}""".formatted(antiguo.getId(), enDias(27));
        json(alta(UUID.randomUUID(), otra).andExpect(status().isCreated()));
        assertThat(jdbc.sql("select count(*) from crm.campana where evento_id = :e").param("e", antiguo.getId())
                .query(Long.class).single()).isEqualTo(2L);
    }

    @Test
    @DisplayName("copiar de una campaña anterior copia todo menos los días")
    void copiarDe() throws Exception {
        String pago = ",\"acceso\":\"PAGO\",\"precio\":150,\"enlacePago\":\"https://pay.hotmart.com/abc\","
                + "\"cupos\":40,\"modalidad\":\"MIXTA\",\"comoLlegar\":\"Puerta lateral\",\"saludoWa\":\"Hola, quiero ir\"";
        JsonNode origen = json(alta(UUID.randomUUID(), nueva("Sanación profunda", enDias(5), pago))
                .andExpect(status().isCreated()));

        String copia = """
                {"eventoId":"%s","copiarDe":"%s",
                 "campana":{"dias":[{"fecha":"%s","inicio":"10:00","fin":"13:00"}],"ciudad":"Arequipa","sede":"Hotel Libertador"},
                 "prepararConIA":false}""".formatted(origen.get("eventoId").asString(), origen.get("campanaId").asString(),
                enDias(40));
        JsonNode r = json(alta(UUID.randomUUID(), copia).andExpect(status().isCreated()));

        JsonNode campana = leer("/api/admin/campanas/" + r.get("campanaId").asString());
        assertThat(campana.get("acceso").asString()).isEqualTo("PAGO");
        assertThat(campana.get("precio").decimalValue()).isEqualByComparingTo("150");
        assertThat(campana.get("moneda").asString()).isEqualTo("PEN");
        assertThat(campana.get("cupos").asInt()).isEqualTo(40);
        assertThat(campana.get("modalidad").asString()).isEqualTo("MIXTA");
        assertThat(campana.get("comoLlegar").asString()).isEqualTo("Puerta lateral");
        assertThat(campana.get("saludoWa").asString()).isEqualTo("Hola, quiero ir");
        assertThat(campana.get("dias")).hasSize(1);
        assertThat(campana.get("dias").get(0).get("fecha").asString()).isEqualTo(enDias(40).toString());
        // El nombre por defecto («Arequipa · <mes>») no choca: si ya existe, lleva un número.
        assertThat(campana.get("nombre").asString()).isNotEqualTo(leer("/api/admin/campanas/"
                + origen.get("campanaId").asString()).get("nombre").asString());
    }

    @Test
    @DisplayName("un día del evento ya ocupado por otra campaña con otro horario es un 409 dia_ocupado en llano")
    void diaOcupado() throws Exception {
        JsonNode primera = json(alta(UUID.randomUUID(), nueva("Mente en calma", enDias(15), ""))
                .andExpect(status().isCreated()));
        String mismaFecha = """
                {"eventoId":"%s","campana":{"nombre":"Otra","dias":[{"fecha":"%s","inicio":"09:00","fin":"12:00"}],
                 "ciudad":"Arequipa","sede":"Otro lugar"},"prepararConIA":false}"""
                .formatted(primera.get("eventoId").asString(), enDias(15));

        JsonNode r = json(alta(UUID.randomUUID(), mismaFecha).andExpect(status().isConflict()));
        assertThat(r.get("codigo").asString()).isEqualTo("dia_ocupado");
        assertThat(r.get("detail").asString()).contains("Ese día ya tiene una campaña");
    }

    @Test
    @DisplayName("con «Preparar con IA» la landing y el flyer quedan preparándose y luego listos, sin publicar nada")
    void conIa() throws Exception {
        String cuerpo = nueva("Despertar interior", enDias(9), "").replace("\"prepararConIA\":false", "\"prepararConIA\":true");
        JsonNode r = json(alta(UUID.randomUUID(), cuerpo).andExpect(status().isCreated()));

        assertThat(r.get("borradores")).hasSize(2);
        JsonNode lista = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/admin/campanas/" + r.get("campanaId").asString() + "/preparacion")).andExpect(status().isOk()));
        assertThat(lista.get("publicada").asBoolean()).isFalse();
        assertThat(jdbc.sql("select estado from crm.borrador_ia where tipo = 'LANDING'").query(String.class).single())
                .isEqualTo("LISTO");
        // La landing de la IA se subió como versión, pero nadie la aprobó.
        JsonNode variante = leer("/api/admin/variantes/" + r.get("varianteId").asString());
        assertThat(variante.get("versionVigente").asInt()).isEqualTo(1);
        assertThat(sinValor(variante, "versionAprobada")).isTrue();
        assertThat(eventos.findById(UUID.fromString(r.get("eventoId").asString())).orElseThrow().isPublicado()).isFalse();
    }
}
