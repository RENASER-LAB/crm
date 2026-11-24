package com.renaser.crm.renaser_crm.conocimiento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * «Lo que el bot sabe en general» (spec 011, T025): crear idempotente por {@code Idempotency-Key},
 * cambiar con la revisión vista, retirar sin borrar, errores por campo en llano y auditoría.
 */
class FaqAdminIT extends PruebaDeIntegracion {

    private static final String BASE = "/api/admin/conocimiento/faq";

    @Autowired
    ObjectMapper json;

    @BeforeEach
    @AfterEach
    void sinPreguntas() {
        // Ninguna otra suite crea preguntas; se limpian aquí para no dejarle al feed una de más.
        jdbc.sql("delete from crm.conocimiento_faq").update();
    }

    private ResultActions crear(String clave, String cuerpo) throws Exception {
        var peticion = post(BASE).contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (clave != null) peticion.header("Idempotency-Key", clave);
        return mvc.perform(peticion);
    }

    private JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private static final String DONDE = """
            {"pregunta":"¿Dónde quedan?","palabras":["  dónde quedan ","Dónde  Quedan","dirección","ubicación"],
             "respuesta":"Estamos en Av. Ejército 101, Arequipa. Atendemos de 9 a 18 h."}
            """;

    @Test
    @DisplayName("crear la aprueba como consola, limpia las palabras y lo deja en la auditoría")
    void crear() throws Exception {
        String clave = Uuid7.nuevo().toString();
        JsonNode faq = leer(crear(clave, DONDE).andExpect(status().isCreated()));

        assertThat(faq.path("id").asString()).isEqualTo(clave);
        assertThat(faq.path("revision").asLong()).isEqualTo(1);
        assertThat(faq.path("retirada").asBoolean()).isFalse();
        assertThat(faq.path("aprobadaPor").asString()).isEqualTo("consola");
        assertThat(faq.path("aprobadaEn").isString()).isTrue();
        assertThat(faq.path("pregunta").asString()).isEqualTo("¿Dónde quedan?");
        // Recortadas, con un solo espacio y sin repetir «dónde quedan».
        assertThat(faq.path("palabras").valueStream().map(JsonNode::asString).toList())
                .containsExactly("dónde quedan", "dirección", "ubicación");

        List<String> enBase = new GestionFaqLectura(jdbc).palabras(UUID.fromString(clave));
        assertThat(enBase).containsExactly("dónde quedan", "dirección", "ubicación");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FAQ_PUBLICADA' and entidad = 'FAQ' and entidad_id = ?")
                .param(UUID.fromString(clave)).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select actor from crm.auditoria where accion = 'FAQ_PUBLICADA'").query(String.class).single())
                .isEqualTo("consola");
    }

    @Test
    @DisplayName("repetir con la misma clave devuelve la misma; con otro cuerpo es un 409")
    void crearEsIdempotente() throws Exception {
        String clave = Uuid7.nuevo().toString();
        JsonNode primera = leer(crear(clave, DONDE).andExpect(status().isCreated()));
        JsonNode repetida = leer(crear(clave, DONDE).andExpect(status().isCreated()));
        assertThat(repetida).isEqualTo(primera);
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_faq").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FAQ_PUBLICADA'").query(Long.class).single())
                .isEqualTo(1);

        JsonNode otra = leer(crear(clave, DONDE.replace("9 a 18 h", "10 a 19 h")).andExpect(status().isConflict()));
        assertThat(otra.path("code").asString()).isEqualTo("clave_reutilizada");
    }

    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private static final UUID OTRA_MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000002");

    private String cuerpoDeMarca(UUID marca, String respuesta) {
        return """
                {"pregunta":"¿Tiene costo?","palabras":["costo","precio"],"respuesta":"%s","marcaId":"%s"}
                """.formatted(respuesta, marca);
    }

    private JsonNode listar(String consulta) throws Exception {
        return leer(mvc.perform(get(BASE + consulta)).andExpect(status().isOk()));
    }

    @Test
    @DisplayName("C1: una pregunta de marca se lista con marcaId y nunca se mezcla con las generales ni con las de otra marca")
    void cerebroDeLaMarca() throws Exception {
        crear(Uuid7.nuevo().toString(), DONDE).andExpect(status().isCreated());
        JsonNode deMarca = leer(crear(Uuid7.nuevo().toString(), cuerpoDeMarca(MARCA, "Es gratuito, solo debes inscribirte."))
                .andExpect(status().isCreated()));
        crear(Uuid7.nuevo().toString(), cuerpoDeMarca(OTRA_MARCA, "Cuesta lo que dice la web.")).andExpect(status().isCreated());
        assertThat(deMarca.path("marcaId").asString()).isEqualTo(MARCA.toString());

        // Sin marcaId, solo las generales; con marcaId, solo las de esa marca.
        JsonNode generales = listar("");
        assertThat(generales).hasSize(1);
        assertThat(generales.get(0).path("pregunta").asString()).isEqualTo("¿Dónde quedan?");
        assertThat(generales.get(0).has("marcaId")).isFalse();
        JsonNode suyas = listar("?marcaId=" + MARCA);
        assertThat(suyas).hasSize(1);
        assertThat(suyas.get(0).path("respuesta").asString()).isEqualTo("Es gratuito, solo debes inscribirte.");
        assertThat(listar("?marcaId=" + UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("C1: marca inexistente da 404 y archivada da 409; el PUT no cambia la marca; retirar la deja en su lista")
    void marcaDeLaPregunta() throws Exception {
        crear(Uuid7.nuevo().toString(), cuerpoDeMarca(UUID.randomUUID(), "No existe esa marca.")).andExpect(status().isNotFound());
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(OTRA_MARCA).update();
        JsonNode r = leer(crear(Uuid7.nuevo().toString(), cuerpoDeMarca(OTRA_MARCA, "Archivada.")).andExpect(status().isConflict()));
        assertThat(r.path("code").asString()).isEqualTo("marca_archivada");
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_faq").query(Long.class).single()).isZero();

        String id = Uuid7.nuevo().toString();
        crear(id, cuerpoDeMarca(MARCA, "Es gratuito, solo debes inscribirte.")).andExpect(status().isCreated());
        // Repetir la misma clave con otra marca no es la misma solicitud.
        crear(id, cuerpoDeMarca(OTRA_MARCA, "Es gratuito, solo debes inscribirte.")).andExpect(status().isConflict());

        JsonNode cambiada = leer(mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                {"pregunta":"¿Tiene costo?","palabras":["costo"],"respuesta":"Ahora cuesta algo.","marcaId":"%s","expectedRevision":1}
                """.formatted(OTRA_MARCA))).andExpect(status().isOk()));
        assertThat(cambiada.path("marcaId").asString()).isEqualTo(MARCA.toString());
        assertThat(cambiada.path("revision").asLong()).isEqualTo(2);

        mvc.perform(delete(BASE + "/" + id)).andExpect(status().isNoContent());
        JsonNode suyas = listar("?marcaId=" + MARCA);
        assertThat(suyas).hasSize(1);
        assertThat(suyas.get(0).path("retirada").asBoolean()).isTrue();
        assertThat(listar("")).isEmpty();
    }

    @Test
    @DisplayName("C1: una pregunta general conserva su contenido, con o sin marcas de por medio")
    void laGeneralNoCambia() throws Exception {
        String id = Uuid7.nuevo().toString();
        JsonNode antes = leer(crear(id, DONDE).andExpect(status().isCreated()));
        crear(Uuid7.nuevo().toString(), cuerpoDeMarca(MARCA, "Es gratuito, solo debes inscribirte.")).andExpect(status().isCreated());
        JsonNode despues = listar("").get(0);
        assertThat(despues.path("id").asString()).isEqualTo(id);
        assertThat(despues.path("revision").asLong()).isEqualTo(antes.path("revision").asLong());
        assertThat(despues.path("palabras")).isEqualTo(antes.path("palabras"));
        assertThat(despues.path("respuesta")).isEqualTo(antes.path("respuesta"));
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_faq where id = ? and marca_id is null")
                .param(UUID.fromString(id)).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    @DisplayName("sin clave, o con una que no es UUIDv7, no se guarda nada")
    void claveObligatoria() throws Exception {
        crear(null, DONDE).andExpect(status().isBadRequest());
        crear(UUID.randomUUID().toString(), DONDE).andExpect(status().isBadRequest());
        crear("no-es-un-uuid", DONDE).andExpect(status().isBadRequest());
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_faq").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("los errores llegan por campo y en llano")
    void erroresPorCampo() throws Exception {
        JsonNode r = leer(crear(Uuid7.nuevo().toString(), """
                {"pregunta":"¿Y?","palabras":["   "],"respuesta":"%s"}
                """.formatted("x".repeat(2001))).andExpect(status().isUnprocessableEntity()));
        assertThat(r.path("campos").path("pregunta").asString()).contains("al menos 5 letras");
        assertThat(r.path("campos").path("palabras").asString()).contains("al menos una palabra");
        assertThat(r.path("campos").path("respuesta").asString()).contains("hasta 2000");

        r = leer(crear(Uuid7.nuevo().toString(), """
                {"pregunta":"¿Hay estacionamiento?","palabras":["parqueo","x"],"respuesta":"Sí, al frente del local."}
                """).andExpect(status().isUnprocessableEntity()));
        assertThat(r.path("campos").path("palabras").asString()).contains("«x» es muy corta");
        assertThat(r.path("campos").has("pregunta")).isFalse();

        r = leer(crear(Uuid7.nuevo().toString(), """
                {"pregunta":"¿Hay estacionamiento?","palabras":["%s"],"respuesta":"Sí, al frente del local."}
                """.formatted("a".repeat(61))).andExpect(status().isUnprocessableEntity()));
        assertThat(r.path("campos").path("palabras").asString()).contains("hasta 60 letras");
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_faq").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("cambiar exige la revisión vista; repetir el mismo cambio no crea otra")
    void cambiarConRevision() throws Exception {
        String id = Uuid7.nuevo().toString();
        crear(id, DONDE).andExpect(status().isCreated());
        String cambio = """
                {"pregunta":"¿Dónde quedan?","palabras":["dónde quedan","dirección"],
                 "respuesta":"Ahora estamos en Calle Mercaderes 200, Arequipa.","expectedRevision":%d}
                """;

        JsonNode nueva = leer(mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1))).andExpect(status().isOk()));
        assertThat(nueva.path("revision").asLong()).isEqualTo(2);
        assertThat(nueva.path("respuesta").asString()).contains("Mercaderes");

        // La respuesta se perdió y la consola repite lo mismo: no es un conflicto ni sube a 3.
        JsonNode repetida = leer(mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1))).andExpect(status().isOk()));
        assertThat(repetida.path("revision").asLong()).isEqualTo(2);

        // Otra persona con la revisión 1 en pantalla y otro texto: 409 con la vigente.
        JsonNode conflicto = leer(mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1).replace("Mercaderes 200", "Santa Catalina 5"))).andExpect(status().isConflict()));
        assertThat(conflicto.path("code").asString()).isEqualTo("revision_obsoleta");
        assertThat(conflicto.path("detail").asString()).contains("Otra persona cambió");
        assertThat(conflicto.path("actual").path("revision").asLong()).isEqualTo(2);
        assertThat(conflicto.path("actual").path("respuesta").asString()).contains("Mercaderes");

        // Guardar sin cambios no gasta una revisión.
        JsonNode igual = leer(mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(2))).andExpect(status().isOk()));
        assertThat(igual.path("revision").asLong()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FAQ_PUBLICADA'").query(Long.class).single())
                .isEqualTo(2);

        mvc.perform(put(BASE + "/" + Uuid7.nuevo()).contentType(MediaType.APPLICATION_JSON).content(cambio.formatted(1)))
                .andExpect(status().isNotFound());
        mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"pregunta\":\"¿Dónde quedan?\",\"palabras\":[\"dónde\"],\"respuesta\":\"En Arequipa.\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("retirar no borra: sube la revisión, queda en la lista al final y no se puede editar")
    void retirar() throws Exception {
        String vieja = Uuid7.nuevo().toString();
        crear(vieja, DONDE).andExpect(status().isCreated());
        String nueva = Uuid7.nuevo().toString();
        crear(nueva, """
                {"pregunta":"¿Hay estacionamiento?","palabras":["estacionamiento","parqueo"],"respuesta":"Sí, al frente del local."}
                """).andExpect(status().isCreated());

        mvc.perform(delete(BASE + "/" + vieja)).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/" + vieja)).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/" + Uuid7.nuevo())).andExpect(status().isNotFound());

        JsonNode lista = leer(mvc.perform(get(BASE)).andExpect(status().isOk()));
        assertThat(lista).hasSize(2);
        assertThat(lista.get(0).path("id").asString()).isEqualTo(nueva);
        assertThat(lista.get(1).path("id").asString()).isEqualTo(vieja);
        assertThat(lista.get(1).path("retirada").asBoolean()).isTrue();
        assertThat(lista.get(1).path("revision").asLong()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FAQ_RETIRADA'").query(Long.class).single())
                .isEqualTo(1);

        JsonNode conflicto = leer(mvc.perform(put(BASE + "/" + vieja).contentType(MediaType.APPLICATION_JSON).content("""
                {"pregunta":"¿Dónde quedan?","palabras":["dónde"],"respuesta":"En Arequipa, centro.","expectedRevision":2}
                """)).andExpect(status().isConflict()));
        assertThat(conflicto.path("code").asString()).isEqualTo("faq_retirada");
    }

    private static final String TARDA = """
            {"pregunta":"¿Cuánto tarda el proceso?","palabras":["cuánto tarda","cuánto tiempo"],
             "respuesta":"Suele tardar unas dos semanas desde que terminas la prueba.","publico":"%s"%s}
            """;

    @Test
    @DisplayName("«Para quién»: GENERAL por defecto, POSTULANTES se guarda y cambiarlo sube la revisión (spec 014)")
    void paraQuien() throws Exception {
        String general = Uuid7.nuevo().toString();
        assertThat(leer(crear(general, DONDE).andExpect(status().isCreated())).path("publico").asString())
                .isEqualTo("GENERAL");
        assertThat(jdbc.sql("select publico from crm.conocimiento_faq where id = ?").param(UUID.fromString(general))
                .query(String.class).single()).isEqualTo("GENERAL");

        String postulantes = Uuid7.nuevo().toString();
        JsonNode creada = leer(crear(postulantes, TARDA.formatted("POSTULANTES", "")).andExpect(status().isCreated()));
        assertThat(creada.path("publico").asString()).isEqualTo("POSTULANTES");
        // Repetir la misma clave para otro público es otro cuerpo.
        assertThat(leer(crear(postulantes, TARDA.formatted("GENERAL", "")).andExpect(status().isConflict()))
                .path("code").asString()).isEqualTo("clave_reutilizada");

        // Cambiar solo «Para quién» es un cambio: sube la revisión y queda en la auditoría.
        JsonNode cambio = leer(mvc.perform(put(BASE + "/" + postulantes).contentType(MediaType.APPLICATION_JSON)
                .content(TARDA.formatted("GENERAL", ",\"expectedRevision\":1"))).andExpect(status().isOk()));
        assertThat(cambio.path("revision").asLong()).isEqualTo(2);
        assertThat(cambio.path("publico").asString()).isEqualTo("GENERAL");
        // Ahora las dos son para todos.
        JsonNode lista = leer(mvc.perform(get(BASE)).andExpect(status().isOk()));
        assertThat(lista.valueStream().map(f -> f.path("publico").asString()).toList()).containsOnly("GENERAL");

        JsonNode malo = leer(crear(Uuid7.nuevo().toString(), TARDA.formatted("TODOS", ""))
                .andExpect(status().isUnprocessableEntity()));
        assertThat(malo.path("campos").path("publico").asString()).contains("Postulantes de EX");
    }

    /** Lee {@code palabras} tal como quedó en la base (text ARRAY en H2 y en PostgreSQL). */
    record GestionFaqLectura(org.springframework.jdbc.core.simple.JdbcClient jdbc) {
        List<String> palabras(UUID id) {
            return jdbc.sql("select palabras from crm.conocimiento_faq where id = ?").param(id).query((rs, i) -> {
                Object[] valores = (Object[]) rs.getArray(1).getArray();
                return java.util.Arrays.stream(valores).map(Object::toString).toList();
            }).single();
        }
    }
}
