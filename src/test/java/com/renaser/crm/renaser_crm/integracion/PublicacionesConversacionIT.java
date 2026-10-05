package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoInfo;
import com.renaser.crm.renaser_crm.attendee.EventoInfoRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** T033: catálogo resuelto del CRM con fuente, revisión, vigencia, retiradas y cursor. */
class PublicacionesConversacionIT extends BaseConversacionUS4 {
    @Autowired EventoInfoRepository info;
    Evento evento;
    DiaEvento dia;
    UUID campana;
    UUID campanaAjena;

    @BeforeEach
    void prepararCatalogo() {
        evento = eventos.save(new Evento(EVENTO, "us4-publicaciones", "Congreso ficticio", "Auditorio de prueba",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
        dia = crearDiaFuturo(evento);
        campana = campana(evento, dia, "Campaña ficticia", "us4c1");
        Evento ajeno = crearEvento("us4-ajeno", 15, 4);
        campanaAjena = campana(ajeno, crearDiaFuturo(ajeno), "Campaña ajena", "us4c2");
    }

    UUID campana(Evento e, DiaEvento d, String nombre, String codigo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, ?, 'ACTIVA', false, 'prueba', ?, ?)
                """).params(id, e.getId(), d.getId(), nombre, codigo, ahora, ahora).update();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(id, d.getId()).update();
        return id;
    }

    JsonNode feed(String cursor, int limit) throws Exception {
        var peticion = get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN_LECTURA)
                .param("account_id", CUENTA.toString()).param("limit", String.valueOf(limit));
        if (cursor != null) peticion.param("cursor", cursor);
        return json.readTree(mvc.perform(peticion).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** Recorre el feed completo desde un cursor y devuelve los ítems y el último cursor. */
    record Recorrido(List<JsonNode> items, String cursor) { }

    Recorrido recorrer(String desde, int limit) throws Exception {
        List<JsonNode> items = new ArrayList<>();
        String cursor = desde;
        while (true) {
            JsonNode pagina = feed(cursor, limit);
            assertThat(pagina.propertyNames()).containsOnly("items", "next_cursor");
            assertThat(pagina.path("items").size()).isLessThanOrEqualTo(limit);
            if (pagina.path("items").isEmpty()) {
                assertThat(pagina.path("next_cursor").isNull() ? null : pagina.path("next_cursor").asString()).isEqualTo(cursor);
                return new Recorrido(items, cursor);
            }
            pagina.path("items").forEach(items::add);
            cursor = pagina.path("next_cursor").asString();
        }
    }

    @Test
    void publicaEventoYCampanaAutorizadosConFuenteRevisionYVigencia() throws Exception {
        JsonNode pagina = feed(null, 50);
        assertThat(pagina.path("next_cursor").isString()).isTrue();
        assertThat(pagina.path("items")).hasSize(2);
        JsonNode e = pagina.path("items").get(0), c = pagina.path("items").get(1);
        assertThat(e.propertyNames()).containsOnly("source", "external_entity", "revision", "published_at", "valid_until",
                "retired", "content", "approved_by");
        assertThat(e.path("source").asString()).isEqualTo("crm");
        assertThat(e.path("external_entity").asString()).isEqualTo("evento:" + EVENTO);
        assertThat(e.path("revision").asLong()).isEqualTo(1);
        assertThat(e.path("retired").asBoolean()).isFalse();
        assertThat(Instant.parse(e.path("valid_until").asString())).isEqualTo(dia.finEn(zona));
        assertThat(Instant.parse(e.path("valid_until").asString())).isAfter(Instant.parse(e.path("published_at").asString()));
        assertThat(e.path("content").path("type").asString()).isEqualTo("EVENTO");
        assertThat(e.path("content").path("respuesta").asString()).contains("Congreso ficticio", "Auditorio de prueba");
        assertThat(e.path("content").path("facts").path("dias").get(0).path("dia_id").asString()).isEqualTo(dia.getId().toString());
        assertThat(e.path("content").path("facts").path("cierre_registro_min").asInt()).isEqualTo(15);
        // Lo que lee la oferta de inscripción del bot nuevo (dominio/operaciones.py).
        JsonNode hechos = e.path("content").path("facts");
        assertThat(hechos.path("evento_id").asString()).isEqualTo(EVENTO.toString());
        assertThat(hechos.path("inscripcion_whatsapp").isBoolean()).isTrue();
        assertThat(hechos.path("consentimiento").path("texto").asString())
                .isEqualTo(com.renaser.crm.renaser_crm.intake.InscripcionPorWhatsApp.CONSENTIMIENTO_TEXTO);
        assertThat(hechos.path("consentimiento").path("version").asString())
                .isEqualTo(com.renaser.crm.renaser_crm.intake.InscripcionPorWhatsApp.CONSENTIMIENTO_VERSION);
        assertThat(hechos.path("dias").get(0).path("fecha").asString()).isEqualTo(dia.getFecha().toString());
        assertThat(Instant.parse(hechos.path("dias").get(0).path("inicio_utc").asString())).isEqualTo(dia.inicioEn(zona));
        assertThat(c.path("external_entity").asString()).isEqualTo("campana:" + campana);
        assertThat(c.path("content").path("type").asString()).isEqualTo("CAMPANA");
        assertThat(c.path("content").path("facts").path("codigo").asString()).isEqualTo("us4c1");
        // Lo de un evento no autorizado no aparece.
        assertThat(pagina.toString()).doesNotContain(campanaAjena.toString(), "us4-ajeno");
        // Consultar otra vez sin cambios no crea revisiones nuevas.
        assertThat(feed(null, 50)).isEqualTo(pagina);
        assertThat(feed(pagina.path("next_cursor").asString(), 50).path("items")).isEmpty();
        assertThat(jdbc.sql("select count(*) from crm.conversacion_publicacion").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void elCursorRecuperaCambiosYRetiradasSinRepetirLoYaVisto() throws Exception {
        Recorrido inicial = recorrer(null, 1);
        assertThat(inicial.items()).hasSize(2);
        String cursor = inicial.cursor();
        assertThat(feed(cursor, 50).path("items")).isEmpty();

        info.save(new EventoInfo(UUID.randomUUID(), EVENTO, EventoInfo.Tipo.HORARIO, "Abrimos a las 8:30", 1));
        JsonNode cambio = feed(cursor, 50);
        assertThat(cambio.path("items")).hasSize(1);
        assertThat(cambio.path("items").get(0).path("revision").asLong()).isEqualTo(2);
        assertThat(cambio.path("items").get(0).path("content").path("facts").path("info").get(0).path("texto").asString())
                .isEqualTo("Abrimos a las 8:30");

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        evento.actualizarGeneral(evento.getNombre(), null, false);
        eventos.save(evento);
        JsonNode retiradas = feed(cursor, 50);
        assertThat(retiradas.path("items")).hasSize(2);
        for (JsonNode item : retiradas.path("items")) {
            assertThat(item.path("retired").asBoolean()).isTrue();
            assertThat(item.path("valid_until").isNull()).isTrue();
            assertThat(item.path("content").path("facts").isEmpty()).isTrue();
        }
        assertThat(retiradas.path("items")).anyMatch(i -> i.path("external_entity").asString().equals("evento:" + EVENTO)
                && i.path("revision").asLong() == 3);
        assertThat(retiradas.path("items")).anyMatch(i -> i.path("external_entity").asString().equals("campana:" + campana)
                && i.path("revision").asLong() == 2);
        // Un consumidor nuevo ve solo la última revisión de cada entidad.
        JsonNode desdeCero = feed(null, 50);
        assertThat(desdeCero.path("items")).hasSize(2).allMatch(i -> i.path("retired").asBoolean());
        // Y volver a publicar crea una revisión nueva, nunca reutiliza la retirada.
        evento.actualizarGeneral(evento.getNombre(), null, true);
        eventos.save(evento);
        JsonNode vuelta = feed(cursor, 50);
        assertThat(vuelta.path("items")).anyMatch(i -> i.path("external_entity").asString().equals("evento:" + EVENTO)
                && i.path("revision").asLong() == 4 && !i.path("retired").asBoolean());
    }

    @Test
    void cursorAlteradoPaginacionYCredencialSeValidan() throws Exception {
        String cursor = recorrer(null, 1).cursor();
        String alterado = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("1:" + "0".repeat(64)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN_LECTURA)
                .param("account_id", CUENTA.toString()).param("cursor", alterado)).andExpect(status().isUnprocessableEntity());
        mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN_LECTURA)
                .param("account_id", CUENTA.toString()).param("limit", "101")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get(BASE + "/publicaciones").param("account_id", CUENTA.toString())).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN_LECTURA)
                .param("account_id", Uuid7.nuevo().toString())).andExpect(status().isForbidden());
        // Un cursor válido de otra cuenta/credencial no sirve: la firma incluye el contexto.
        mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("cursor", cursor)).andExpect(status().isUnprocessableEntity());
        // Solo lectura: el feed no toca asistentes, eventos ni campañas.
        assertThat(jdbc.sql("select estado from crm.campana where id = ?").param(campana).query(String.class).single()).isEqualTo("ACTIVA");
    }
}
