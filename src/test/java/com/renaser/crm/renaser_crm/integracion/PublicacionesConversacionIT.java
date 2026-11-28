package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/** T033: catálogo resuelto del CRM con fuente, revisión, vigencia, retiradas y cursor. */
class PublicacionesConversacionIT extends BaseConversacionUS4 {
    @Autowired EventoInfoRepository info;
    @Autowired com.renaser.crm.renaser_crm.attendee.GestionEventos gestion;
    @Autowired com.renaser.crm.renaser_crm.attendee.EliminacionDeEventos eliminacion;
    Evento evento;
    DiaEvento dia;
    UUID campana;
    UUID campanaAjena;

    @BeforeEach
    void prepararCatalogo() {
        // Las preguntas frecuentes (V37) entran en el feed de cualquier credencial: se empieza sin ninguna.
        jdbc.sql("delete from crm.conocimiento_faq").update();
        // Las marcas (spec 038) también entran en el feed; aquí se cuentan solo eventos, campañas y preguntas.
        // PublicacionesMarcasIT es la que prueba la publicación de las marcas.
        jdbc.sql("update crm.marca set archivada_en = current_timestamp").update();
        evento =eventos.save(new Evento(EVENTO, "us4-publicaciones", "Congreso ficticio", "Auditorio de prueba",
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
    void unEventoSinCampanasSePublicaComoGratuito() throws Exception {
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA'").update();

        JsonNode evento = null;
        for (JsonNode item : feed(null, 50).path("items")) {
            if (item.path("external_entity").asString().equals("evento:" + EVENTO)) evento = item;
        }

        assertThat(evento).isNotNull();
        assertThat(evento.path("content").path("facts").path("acceso").asString()).isEqualTo("GRATIS");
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
        // Con campañas, el precio sale de ellas: el evento no dice si es gratis (specs/021).
        assertThat(hechos.has("acceso")).isFalse();
        assertThat(hechos.path("consentimiento").path("texto").asString())
                .isEqualTo(com.renaser.crm.renaser_crm.intake.ConsentimientoWhatsApp.TEXTO);
        assertThat(hechos.path("consentimiento").path("version").asString())
                .isEqualTo(com.renaser.crm.renaser_crm.intake.ConsentimientoWhatsApp.VERSION);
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

    /** El ítem vigente del evento: al republicarse pasa al final del feed. */
    JsonNode eventoDelFeed() throws Exception {
        for (JsonNode i : feed(null, 50).path("items")) {
            if (i.path("external_entity").asString().equals("evento:" + EVENTO)) return i;
        }
        throw new AssertionError("el evento no está en el feed");
    }

    @Test
    void elEnlaceDeLaSesionViajaEnElLugarDelDiaYSinEnlaceNoHayCampoNuevo() throws Exception {
        JsonNode antes = eventoDelFeed();
        assertThat(antes.path("content").path("facts").path("dias").get(0).path("lugar").has("enlace_virtual")).isFalse();
        long revisionAntes = antes.path("revision").asLong();

        jdbc.sql("update crm.dia_evento set enlace_virtual = ? where id = ?")
                .params("https://meet.ejemplo.test/sala-a", dia.getId()).update();
        JsonNode con = eventoDelFeed();
        assertThat(con.path("content").path("facts").path("dias").get(0).path("lugar").path("enlace_virtual").asString())
                .isEqualTo("https://meet.ejemplo.test/sala-a");
        assertThat(con.path("revision").asLong()).isGreaterThan(revisionAntes);

        jdbc.sql("update crm.dia_evento set enlace_virtual = null where id = ?").params(dia.getId()).update();
        JsonNode sin = eventoDelFeed();
        assertThat(sin.path("content").path("facts").path("dias").get(0).path("lugar").has("enlace_virtual")).isFalse();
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

    // ------------------------------------------------------------------ lo que el bot sabe en general (spec 011, T026)

    static final String FAQ = "/api/admin/conocimiento/faq";

    UUID crearFaq(String cuerpo) throws Exception {
        String clave = Uuid7.nuevo().toString();
        mvc.perform(post(FAQ).header("Idempotency-Key", clave).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isCreated());
        return UUID.fromString(clave);
    }

    /** Lo que ve la consola de una pregunta: su revisión y si el bot ya la conoce. */
    JsonNode faqEnConsola(UUID id) throws Exception {
        JsonNode lista = json.readTree(mvc.perform(get(FAQ)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode f : lista) if (f.path("id").asString().equals(id.toString())) return f;
        throw new AssertionError("La pregunta " + id + " no está en la lista");
    }

    /** R3 (spec 037): la frase de entrada de la campaña y la de sus variantes activas viajan al bot en los hechos. */
    @Test
    void laFraseDeEntradaDeLaCampanaYDeSusVariantesViajaAlBot() throws Exception {
        JsonNode antes = deLaEntidad(feed(null, 50).path("items"), "campana:" + campana);
        String nombre = antes.path("content").path("facts").path("nombre").asString();
        // Sin saludo_wa, la campaña publica la frase por defecto de la consola: «Hola, quiero info de {nombre}».
        assertThat(antes.path("content").path("facts").path("saludo_wa").asString())
                .isEqualTo("Hola, quiero info de " + nombre);
        String cursor = feed(null, 50).path("next_cursor").asString();

        jdbc.sql("update crm.campana set saludo_wa = 'Quiero mi entrada gratis' where id = ?").param(campana).update();
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, saludo_wa, creado_por, creado_en,"
                + " actualizado_en) values (?, ?, 'Anuncio 1', 'us4v1', 'ACTIVA', 'Quiero ir al taller VIP', 'test', ?, ?)")
                .params(UUID.randomUUID(), campana, t, t).update();
        jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, saludo_wa, creado_por, creado_en,"
                + " actualizado_en) values (?, ?, 'Anuncio viejo', 'us4v2', 'ARCHIVADA', 'Esta ya no corre', 'test', ?, ?)")
                .params(UUID.randomUUID(), campana, t, t).update();

        JsonNode items = feed(cursor, 50).path("items");
        JsonNode r = deLaEntidad(items, "campana:" + campana);
        assertThat(r).as("la campaña cambió y sale como revisión nueva").isNotNull();
        assertThat(r.path("content").path("facts").path("saludo_wa").asString()).isEqualTo("Quiero mi entrada gratis");

        // La variante activa sale como otra publicación CAMPANA, con su código y su frase, atada a su campaña.
        JsonNode v = null;
        for (JsonNode i : items) {
            if (i.path("external_entity").asString().startsWith("variante:")) {
                assertThat(v).as("solo la activa").isNull();
                v = i;
            }
        }
        assertThat(v).isNotNull();
        assertThat(v.path("retired").asBoolean()).isFalse();
        assertThat(v.path("content").path("type").asString()).isEqualTo("CAMPANA");
        JsonNode hechos = v.path("content").path("facts");
        assertThat(hechos.path("codigo").asString()).isEqualTo("us4v1");
        assertThat(hechos.path("saludo_wa").asString()).isEqualTo("Quiero ir al taller VIP");
        assertThat(hechos.path("campana_id").asString()).isEqualTo(campana.toString());
        assertThat(hechos.path("evento_id").asString()).isEqualTo(EVENTO.toString());
        assertThat(hechos.path("variante").asString()).isEqualTo("Anuncio 1");
        assertThat(feed(cursor, 50).toString()).doesNotContain("us4v2", "Esta ya no corre");

        // Una variante sin frase publica la por defecto con el nombre de la CAMPAÑA (como la consola), no el de la variante.
        jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, saludo_wa, creado_por, creado_en,"
                + " actualizado_en) values (?, ?, 'Sin frase', 'us4v3', 'ACTIVA', null, 'test', ?, ?)")
                .params(UUID.randomUUID(), campana, t, t).update();
        for (JsonNode i : feed(cursor, 50).path("items")) {
            if (i.path("content").path("facts").path("codigo").asString().equals("us4v3")) {
                assertThat(i.path("content").path("facts").path("saludo_wa").asString())
                        .isEqualTo("Hola, quiero info de " + nombre);
                return;
            }
        }
        org.junit.jupiter.api.Assertions.fail("la variante sin frase no salió en el feed");

        // Al archivarla, se retira.
        String cursor2 = feed(null, 50).path("next_cursor").asString();
        jdbc.sql("update crm.campana_variante set estado = 'ARCHIVADA' where codigo = 'us4v1'").update();
        JsonNode retirada = null;
        for (JsonNode i : feed(cursor2, 50).path("items")) {
            if (i.path("external_entity").asString().startsWith("variante:")) retirada = i;
        }
        assertThat(retirada).isNotNull();
        assertThat(retirada.path("retired").asBoolean()).isTrue();
    }

    static JsonNode deLaEntidad(Iterable<JsonNode> items, String entidad) {
        for (JsonNode i : items) if (i.path("external_entity").asString().equals(entidad)) return i;
        return null;
    }

    @AfterEach
    void sinPreguntas() {
        jdbc.sql("delete from crm.conocimiento_faq").update();
        com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos.todo(jdbc);
    }

    // ------------------------------------------------------------------ conversación del bot por campaña (spec 012, T008)

    @Test
    void publicaSoloLaVersionVigenteDelRecorridoYLaRetiraConTombstone() throws Exception {
        UUID flujo = com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.flujo(jdbc, campana, "GRATUITO");
        UUID v1 = com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.version(jdbc, flujo, 1,
                com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.DEFINICION);
        // Con borrador o versión sin vigente, el bot no recibe nada.
        String cursor = recorrer(null, 50).cursor();
        assertThat(deLaEntidad(feed(null, 50).path("items"), "recorrido:" + campana)).isNull();

        com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.vigente(jdbc, flujo, v1);
        JsonNode cambio = feed(cursor, 50);
        JsonNode r = deLaEntidad(cambio.path("items"), "recorrido:" + campana);
        assertThat(r).isNotNull();
        assertThat(cambio.path("items")).hasSize(1);
        assertThat(r.path("source").asString()).isEqualTo("crm");
        assertThat(r.path("retired").asBoolean()).isFalse();
        assertThat(r.path("revision").asLong()).isEqualTo(1);
        assertThat(Instant.parse(r.path("valid_until").asString())).isEqualTo(dia.finEn(zona));
        assertThat(r.path("content").path("type").asString()).isEqualTo("RECORRIDO");
        assertThat(r.path("content").path("palabras")).isEmpty();
        JsonNode hechos = r.path("content").path("facts");
        assertThat(hechos.path("campana_id").asString()).isEqualTo(campana.toString());
        assertThat(hechos.path("codigo").asString()).isEqualTo("us4c1");
        assertThat(hechos.path("tipo").asString()).isEqualTo("GRATUITO");
        assertThat(hechos.path("version").asInt()).isEqualTo(1);
        assertThat(hechos.path("huella").asString()).hasSize(64);
        assertThat(hechos.path("definicion").path("inicio").asString()).isEqualTo("bienvenida");
        assertThat(hechos.path("definicion").path("pasos").get(0).path("mensaje").path("texto").asString()).contains("{{evento}}");
        // Una campaña de otro evento no la ve ni la menciona.
        assertThat(feed(null, 50).toString()).doesNotContain(campanaAjena.toString());

        // Publicar la versión 2 y volver a la 1: ambas salen como revisión nueva, con su número de versión.
        UUID v2 = com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.version(jdbc, flujo, 2,
                com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.DEFINICION.replace("Gracias por escribir", "Mil gracias por escribir"));
        com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.vigente(jdbc, flujo, v2);
        cursor = cambio.path("next_cursor").asString();
        r = deLaEntidad(feed(cursor, 50).path("items"), "recorrido:" + campana);
        assertThat(r.path("revision").asLong()).isEqualTo(2);
        assertThat(r.path("content").path("facts").path("version").asInt()).isEqualTo(2);
        cursor = feed(cursor, 50).path("next_cursor").asString();
        com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.vigente(jdbc, flujo, v1);
        r = deLaEntidad(feed(cursor, 50).path("items"), "recorrido:" + campana);
        assertThat(r.path("revision").asLong()).isEqualTo(3);
        assertThat(r.path("content").path("facts").path("version").asInt()).isEqualTo(1);
        cursor = feed(cursor, 50).path("next_cursor").asString();

        // Quitar la conversación propia: tombstone del mismo tipo, sin datos.
        jdbc.sql("update crm.recorrido_flujo set version_vigente_id = null where id = ?").param(flujo).update();
        r = deLaEntidad(feed(cursor, 50).path("items"), "recorrido:" + campana);
        assertThat(r.path("retired").asBoolean()).isTrue();
        assertThat(r.path("revision").asLong()).isEqualTo(4);
        assertThat(r.path("content").path("type").asString()).isEqualTo("RECORRIDO");
        assertThat(r.path("content").path("facts").isEmpty()).isTrue();
        assertThat(r.path("valid_until").isNull()).isTrue();
    }

    @Test
    void archivarLaCampanaRetiraSuRecorrido() throws Exception {
        UUID flujo = com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.flujo(jdbc, campana, "GRATUITO");
        com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.vigente(jdbc, flujo,
                com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.version(jdbc, flujo, 1,
                        com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.DEFINICION));
        String cursor = recorrer(null, 50).cursor();
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        JsonNode r = deLaEntidad(feed(cursor, 50).path("items"), "recorrido:" + campana);
        assertThat(r.path("retired").asBoolean()).isTrue();
        assertThat(deLaEntidad(feed(null, 50).path("items"), "recorrido:" + campana).path("retired").asBoolean()).isTrue();
    }

    @Test
    void archivarElEventoLoRetiraDelBotYRestaurarloLoVuelveAPublicar() throws Exception {
        String cursor = recorrer(null, 50).cursor();
        assertThat(deLaEntidad(feed(null, 50).path("items"), "evento:" + EVENTO).path("retired").asBoolean()).isFalse();

        gestion.archivar(EVENTO);
        JsonNode cambio = feed(cursor, 50);
        assertThat(deLaEntidad(cambio.path("items"), "evento:" + EVENTO).path("retired").asBoolean()).isTrue();
        assertThat(deLaEntidad(cambio.path("items"), "campana:" + campana).path("retired").asBoolean()).isTrue();
        // Conserva el evento y sus datos: solo deja de ofrecerse.
        assertThat(eventos.findById(EVENTO)).isPresent();

        String despues = cambio.path("next_cursor").asString();
        gestion.restaurar(EVENTO);
        JsonNode vuelta = feed(despues, 50);
        assertThat(deLaEntidad(vuelta.path("items"), "evento:" + EVENTO).path("retired").asBoolean()).isFalse();
    }

    @Test
    void eliminarElEventoLimpioRetiraDelBotLoQueYaTeniaPublicado() throws Exception {
        String cursor = recorrer(null, 50).cursor();
        assertThat(deLaEntidad(feed(null, 50).path("items"), "evento:" + EVENTO)).isNotNull();

        eliminacion.eliminar(EVENTO);

        JsonNode cambio = feed(cursor, 50);
        assertThat(deLaEntidad(cambio.path("items"), "evento:" + EVENTO).path("retired").asBoolean()).isTrue();
        assertThat(deLaEntidad(cambio.path("items"), "campana:" + campana).path("retired").asBoolean()).isTrue();
        assertThat(eventos.findById(EVENTO)).isEmpty();
        // Un consumidor nuevo ve solo retiradas de ese evento.
        JsonNode desdeCero = feed(null, 50);
        assertThat(deLaEntidad(desdeCero.path("items"), "evento:" + EVENTO).path("retired").asBoolean()).isTrue();
    }

    @Test
    void publicaLasPreguntasFrecuentesSinCaducidadYMarcaCuandoElBotLasConoce() throws Exception {
        UUID id = crearFaq("""
                {"pregunta":"¿Dónde quedan?","palabras":["dónde quedan","dirección"],
                 "respuesta":"Estamos en Av. Ejército 101, Arequipa."}
                """);
        // Todavía nadie consultó el feed: el bot no la conoce.
        assertThat(faqEnConsola(id).path("elBotLaConoce").asBoolean()).isFalse();

        JsonNode pagina = feed(null, 50);
        assertThat(pagina.path("items")).hasSize(3);
        JsonNode f = deLaEntidad(pagina.path("items"), "faq:" + id);
        assertThat(f).isNotNull();
        assertThat(f.propertyNames()).containsOnly("source", "external_entity", "revision", "published_at", "valid_until",
                "retired", "content", "approved_by");
        assertThat(f.path("source").asString()).isEqualTo("crm");
        assertThat(f.path("revision").asLong()).isEqualTo(1);
        assertThat(f.path("retired").asBoolean()).isFalse();
        // Una FAQ no caduca: el contrato del bot la acepta sin valid_until (Publicacion.vigencia_dinamica).
        assertThat(f.path("valid_until").isNull()).isTrue();
        assertThat(f.path("approved_by").asString()).isEqualTo("consola");
        JsonNode contenido = f.path("content");
        assertThat(contenido.path("type").asString()).isEqualTo("FAQ");
        assertThat(contenido.path("palabras").valueStream().map(JsonNode::asString).toList())
                .containsExactly("dónde quedan", "dirección");
        assertThat(contenido.path("respuesta").asString()).isEqualTo("Estamos en Av. Ejército 101, Arequipa.");
        assertThat(contenido.path("facts").path("faq_id").asString()).isEqualTo(id.toString());
        assertThat(contenido.path("facts").path("faq_revision").asLong()).isEqualTo(1);

        // El bot ya la recibió: la consola lo dice.
        assertThat(faqEnConsola(id).path("elBotLaConoce").asBoolean()).isTrue();
        // Otra consulta sin cambios no crea revisiones.
        assertThat(feed(pagina.path("next_cursor").asString(), 50).path("items")).isEmpty();
        // Es general: no queda atada a ningún evento, así que la recibe cualquier credencial del ámbito.
        assertThat(jdbc.sql("select evento_id from crm.conversacion_publicacion where entidad_externa = ?")
                .param("faq:" + id).query(UUID.class).single()).isEqualTo(new UUID(0L, 0L));
    }

    @Test
    void cambiarYRetirarUnaPreguntaSaleComoRevisionNuevaYTombstone() throws Exception {
        UUID id = crearFaq("""
                {"pregunta":"¿Hay estacionamiento?","palabras":["estacionamiento","parqueo"],"respuesta":"Sí, al frente del local."}
                """);
        String cursor = recorrer(null, 50).cursor();

        mvc.perform(put(FAQ + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"pregunta":"¿Hay estacionamiento?","palabras":["estacionamiento","parqueo","cochera"],
                 "respuesta":"Sí, gratis, al frente del local.","expectedRevision":1}
                """)).andExpect(status().isOk());
        assertThat(faqEnConsola(id).path("elBotLaConoce").asBoolean()).isFalse();
        JsonNode cambio = feed(cursor, 50);
        assertThat(cambio.path("items")).hasSize(1);
        JsonNode item = cambio.path("items").get(0);
        assertThat(item.path("external_entity").asString()).isEqualTo("faq:" + id);
        assertThat(item.path("revision").asLong()).isEqualTo(2);
        assertThat(item.path("content").path("respuesta").asString()).isEqualTo("Sí, gratis, al frente del local.");
        assertThat(item.path("content").path("palabras")).hasSize(3);
        assertThat(faqEnConsola(id).path("elBotLaConoce").asBoolean()).isTrue();
        cursor = cambio.path("next_cursor").asString();

        mvc.perform(delete(FAQ + "/" + id)).andExpect(status().isNoContent());
        // Retirada pero el bot todavía no se enteró.
        assertThat(faqEnConsola(id).path("elBotLaConoce").asBoolean()).isFalse();
        JsonNode retirada = feed(cursor, 50);
        assertThat(retirada.path("items")).hasSize(1);
        item = retirada.path("items").get(0);
        assertThat(item.path("retired").asBoolean()).isTrue();
        assertThat(item.path("revision").asLong()).isEqualTo(3);
        assertThat(item.path("valid_until").isNull()).isTrue();
        assertThat(item.path("content").path("type").asString()).isEqualTo("FAQ");
        assertThat(item.path("content").path("palabras")).isEmpty();
        assertThat(item.path("content").path("facts").isEmpty()).isTrue();
        assertThat(faqEnConsola(id).path("elBotLaConoce").asBoolean()).isTrue();
        // Un consumidor nuevo solo ve la retirada.
        assertThat(deLaEntidad(feed(null, 50).path("items"), "faq:" + id).path("retired").asBoolean()).isTrue();
    }

    @Test
    void unaPreguntaParaPostulantesViajaConPublicoYLasGeneralesNoSeRepublican() throws Exception {
        UUID general = crearFaq("""
                {"pregunta":"¿Dónde quedan?","palabras":["dónde quedan"],"respuesta":"Estamos en Av. Ejército 101, Arequipa."}
                """);
        String cursor = recorrer(null, 50).cursor();
        UUID postulantes = crearFaq("""
                {"pregunta":"¿Cuánto tarda el proceso?","palabras":["cuánto tarda","cuánto tiempo"],
                 "respuesta":"Suele tardar unas dos semanas.","publico":"POSTULANTES"}
                """);
        JsonNode nuevos = feed(cursor, 50);
        // Solo llega la nueva: la general no cambia su contenido ni se republica (AC-17).
        assertThat(nuevos.path("items")).hasSize(1);
        JsonNode item = nuevos.path("items").get(0);
        assertThat(item.path("external_entity").asString()).isEqualTo("faq:" + postulantes);
        assertThat(item.path("content").path("publico").asString()).isEqualTo("POSTULANTES");
        assertThat(deLaEntidad(feed(null, 50).path("items"), "faq:" + general).path("content").has("publico")).isFalse();
        assertThat(faqEnConsola(postulantes).path("publico").asString()).isEqualTo("POSTULANTES");
        assertThat(faqEnConsola(general).path("publico").asString()).isEqualTo("GENERAL");

        // Cambiar «Para quién» sube la revisión y la republica.
        cursor = nuevos.path("next_cursor").asString();
        mvc.perform(put(FAQ + "/" + general).contentType(MediaType.APPLICATION_JSON).content("""
                {"pregunta":"¿Dónde quedan?","palabras":["dónde quedan"],"respuesta":"Estamos en Av. Ejército 101, Arequipa.",
                 "publico":"POSTULANTES","expectedRevision":1}
                """)).andExpect(status().isOk());
        JsonNode cambio = feed(cursor, 50);
        assertThat(cambio.path("items")).hasSize(1);
        assertThat(cambio.path("items").get(0).path("revision").asLong()).isEqualTo(2);
        assertThat(cambio.path("items").get(0).path("content").path("publico").asString()).isEqualTo("POSTULANTES");
    }

    @Test
    void unaPreguntaSinAprobarNoSePublicaYUnaRetiradaSinPublicarNoDejaRastro() throws Exception {
        UUID sinAprobar = Uuid7.nuevo();
        jdbc.sql("insert into crm.conocimiento_faq (id, pregunta, palabras, respuesta) values (?, ?, ?, ?)")
                .params(sinAprobar, "¿Atienden domingos?", new String[] {"domingo"}, "No, de lunes a sábado.").update();
        UUID retiradaAntes = crearFaq("""
                {"pregunta":"¿Cuánto cuesta?","palabras":["precio","cuesta"],"respuesta":"Depende del evento."}
                """);
        mvc.perform(delete(FAQ + "/" + retiradaAntes)).andExpect(status().isNoContent());

        JsonNode pagina = feed(null, 50);
        assertThat(pagina.path("items")).hasSize(2);
        assertThat(pagina.toString()).doesNotContain(sinAprobar.toString(), retiradaAntes.toString());
        // Nunca llegó al bot: no hay nada que olvidar.
        assertThat(faqEnConsola(retiradaAntes).path("elBotLaConoce").asBoolean()).isTrue();
    }

    // ------------------------------------------------------------------ datos de la campaña (spec 011, T038)

    @Test
    void laCampanaLlevaCiudadComoLlegarAccesoYQuienDirige() throws Exception {
        // Gratis y sin datos nuevos: solo dice que es gratis; nada vacío viaja.
        JsonNode antes = deLaEntidad(feed(null, 50).path("items"), "campana:" + campana).path("content").path("facts");
        assertThat(antes.path("acceso").asString()).isEqualTo("GRATIS");
        assertThat(antes.has("ciudad")).isFalse();
        assertThat(antes.has("precio")).isFalse();
        assertThat(antes.has("quien_dirige")).isFalse();

        // Quién dirige se escribe en el evento y la campaña lo hereda.
        jdbc.sql("update crm.evento set quien_dirige = ? where id = ?").params("Ana Torres", EVENTO).update();
        jdbc.sql("""
                update crm.campana set ciudad = ?, como_llegar = ?, acceso = 'PAGO', precio = ?, moneda = 'PEN', enlace_pago = ?
                where id = ?
                """).params("Arequipa", "Entrada por la puerta lateral; hay estacionamiento al frente.",
                new java.math.BigDecimal("150.00"), "https://pago.ficticio.pe/renaser", campana).update();
        JsonNode pago = deLaEntidad(feed(null, 50).path("items"), "campana:" + campana);
        assertThat(pago.path("revision").asLong()).isEqualTo(2);
        JsonNode hechos = pago.path("content").path("facts");
        assertThat(hechos.path("ciudad").asString()).isEqualTo("Arequipa");
        assertThat(hechos.path("como_llegar").asString()).startsWith("Entrada por la puerta lateral");
        assertThat(hechos.path("acceso").asString()).isEqualTo("PAGO");
        assertThat(hechos.path("precio").asString()).isEqualTo("150.00");
        assertThat(hechos.path("moneda").asString()).isEqualTo("PEN");
        assertThat(hechos.path("enlace_pago").asString()).isEqualTo("https://pago.ficticio.pe/renaser");
        assertThat(hechos.path("quien_dirige").asString()).isEqualTo("Ana Torres");

        // Si la campaña tiene su propio quién dirige, gana el suyo.
        jdbc.sql("update crm.campana set quien_dirige = ? where id = ?").params("Luis Paredes", campana).update();
        assertThat(deLaEntidad(feed(null, 50).path("items"), "campana:" + campana).path("content").path("facts")
                .path("quien_dirige").asString()).isEqualTo("Luis Paredes");
    }

    /** Specs/013: el catálogo de grupos activos y el grupo efectivo de cada campaña viajan por el feed. */
    @Test
    void elCatalogoDeGruposYElGrupoEfectivoDeLaCampanaViajanPorElFeed() throws Exception {
        assertThat(deLaEntidad(feed(null, 50).path("items"), "grupos:catalogo")).isNull();
        String aqp = "https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX", cusco = "https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7";
        UUID gAqp = grupo("Arequipa", aqp, "arequipa", false, true), gCusco = grupo("Cusco", cusco, "cusco", false, true);
        grupo("Apagado", "https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj", "tacna", false, false);

        JsonNode pagina = feed(null, 50);
        JsonNode catalogo = deLaEntidad(pagina.path("items"), "grupos:catalogo");
        assertThat(catalogo.path("content").path("type").asString()).isEqualTo("GRUPOS");
        assertThat(catalogo.path("retired").asBoolean()).isFalse();
        assertThat(catalogo.path("valid_until").isNull()).isTrue();
        JsonNode grupos = catalogo.path("content").path("facts").path("grupos");
        assertThat(grupos).hasSize(2);
        assertThat(grupos.get(0).path("nombre").asString()).isEqualTo("Arequipa");
        assertThat(grupos.get(0).path("enlace").asString()).isEqualTo(aqp);
        assertThat(grupos.get(0).path("ciudades").get(0).asString()).isEqualTo("arequipa");
        assertThat(grupos.get(0).path("fuera_del_peru").asBoolean()).isFalse();
        assertThat(pagina.toString()).doesNotContain("Apagado");
        // Sin grupo, la campaña no lleva el hecho.
        assertThat(deLaEntidad(pagina.path("items"), "campana:" + campana).path("content").path("facts")
                .has("grupo_whatsapp_id")).isFalse();

        // El del evento es el de la campaña mientras ella no tenga el suyo; el propio manda.
        jdbc.sql("update crm.evento set grupo_whatsapp_id = ? where id = ?").params(gCusco, EVENTO).update();
        JsonNode delEvento = deLaEntidad(feed(null, 50).path("items"), "campana:" + campana).path("content").path("facts");
        assertThat(delEvento.path("grupo_whatsapp_id").asString()).isEqualTo(gCusco.toString());
        assertThat(delEvento.path("grupo_origen").asString()).isEqualTo("EVENTO");
        jdbc.sql("update crm.campana set grupo_whatsapp_id = ? where id = ?").params(gAqp, campana).update();
        JsonNode propio = deLaEntidad(feed(null, 50).path("items"), "campana:" + campana).path("content").path("facts");
        assertThat(propio.path("grupo_whatsapp_id").asString()).isEqualTo(gAqp.toString());
        assertThat(propio.path("grupo_origen").asString()).isEqualTo("CAMPANA");

        // Apagar el grupo de la campaña la deja con el del evento; apagar todos retira el catálogo.
        jdbc.sql("update crm.grupo_whatsapp set activo = false where id = ?").param(gAqp).update();
        assertThat(deLaEntidad(feed(null, 50).path("items"), "campana:" + campana).path("content").path("facts")
                .path("grupo_origen").asString()).isEqualTo("EVENTO");
        jdbc.sql("update crm.grupo_whatsapp set activo = false").update();
        JsonNode retirado = deLaEntidad(feed(null, 50).path("items"), "grupos:catalogo");
        assertThat(retirado.path("retired").asBoolean()).isTrue();
        assertThat(retirado.path("content").path("type").asString()).isEqualTo("GRUPOS");
    }

    UUID grupo(String nombre, String enlace, String ciudad, boolean fuera, boolean activo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.grupo_whatsapp (id, nombre, enlace, ciudades, ciudades_texto, fuera_del_peru, activo, revision,
                creado_por, creado_en, actualizado_en) values (?, ?, ?, ?, ?, ?, ?, 1, 'prueba', ?, ?)
                """).params(id, nombre, enlace, new String[] {ciudad}, new String[] {ciudad}, fuera, activo, ahora, ahora)
                .update();
        return id;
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
