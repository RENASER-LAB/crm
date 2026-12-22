package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.testimonios.aplicacion.TareaDeTestimonios;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/**
 * Spec 044, G7, G8, C-11 a C-13: el banco de testimonios de punta a punta en H2. El bot entrega el resumen, el permiso (con su evidencia) y el
 * video; el banco por defecto solo muestra lo que tiene permiso, sin teléfonos; al revocar se oculta y el archivo se borra a los 7 días, una sola vez.
 */
class TestimoniosIT extends BaseConversacionUS4 {

    private static final UUID RENASER = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private static final UUID OTRA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    private static final String RUTA = BASE + "/testimonios";
    private static final String EVIDENCIA = "{\"texto\":\"sí, con mi nombre\",\"hora\":\"2026-11-27T15:00:00Z\",\"version_pregunta\":\"v1\",\"via\":\"texto\"}";

    @Autowired AlmacenDeArchivos almacen;
    @Autowired TareaDeTestimonios tarea;

    private ResultActions entregar(String cuerpo) throws Exception {
        return mvc.perform(post(RUTA).header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private String resumen(String conversacion, UUID marca, String texto) {
        return "{\"tipo\":\"RESUMEN\",\"conversacion_ref\":\"" + conversacion + "\",\"referencia\":\"leccion:1\",\"account_id\":\"" + CUENTA
                + "\",\"marca_id\":\"" + marca + "\",\"telefono\":\"51987654321\",\"pedido\":\"p-1\",\"canal\":\"TEXTO\",\"programa\":\"Curso\",\"resumen\":\"" + texto + "\"}";
    }

    private String permiso(String conversacion, UUID marca, String permiso, String nombre) {
        return "{\"tipo\":\"PERMISO\",\"conversacion_ref\":\"" + conversacion + "\",\"referencia\":\"leccion:1\",\"account_id\":\"" + CUENTA + "\",\"marca_id\":\"" + marca
                + "\",\"permiso\":\"" + permiso + "\"" + (nombre == null ? "" : ",\"nombre_publico\":\"" + nombre + "\"")
                + ",\"evidencia\":" + EVIDENCIA + "}";
    }

    private UUID conPermiso(String conversacion, UUID marca, String permiso, String nombre) throws Exception {
        entregar(resumen(conversacion, marca, "Me sirvió mucho")).andExpect(status().is2xxSuccessful());
        JsonNode r = json.readTree(entregar(permiso(conversacion, marca, permiso, nombre)).andExpect(status().is2xxSuccessful()).andReturn().getResponse()
                .getContentAsString());
        return UUID.fromString(r.path("id").asString());
    }

    private JsonNode banco(String consulta) throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/testimonios" + consulta)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions subir(UUID id, String tipo, byte[] bytes) throws Exception {
        return mvc.perform(put(RUTA + "/" + id + "/archivo").header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(tipo).content(bytes));
    }

    @Test
    @DisplayName("sin marca_id la marca sale del número (cuenta_marca) y el teléfono que manda el bot no se guarda")
    void marcaDelNumero() throws Exception {
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, OTRA).update();
        entregar("{\"tipo\":\"RESUMEN\",\"conversacion_ref\":\"c-9\",\"referencia\":\"leccion:1\",\"account_id\":\"" + CUENTA
                + "\",\"telefono\":\"51987654321\",\"resumen\":\"Me sirvió\"}").andExpect(status().isCreated());
        assertThat(jdbc.sql("select marca_id from crm.testimonio").query(UUID.class).single()).isEqualTo(OTRA);
        assertThat(jdbc.sql("select count(*) from crm.testimonio where resumen like '%51987654321%' or conversacion_ref like '%51987654321%'")
                .query(Long.class).single()).isZero();
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        entregar("{\"tipo\":\"RESUMEN\",\"conversacion_ref\":\"c-10\",\"referencia\":\"leccion:1\",\"account_id\":\"" + CUENTA
                + "\",\"resumen\":\"x\"}").andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("el resumen crea el testimonio y repetir la misma entrega no duplica")
    void resumenIdempotente() throws Exception {
        entregar(resumen("c-1", RENASER, "Me sirvió")).andExpect(status().isCreated());
        entregar(resumen("c-1", RENASER, "Me sirvió")).andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from crm.testimonio").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select estado from crm.testimonio").query(String.class).single()).isEqualTo("RESUMEN");
    }

    @Test
    @DisplayName("el permiso guarda la evidencia y deja CON_PERMISO; el anónimo no guarda nombre aunque lo manden")
    void permisoConEvidencia() throws Exception {
        UUID con = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana Pérez");
        UUID anonimo = conPermiso("c-2", RENASER, "ANONIMO", "Luis");
        var fila = jdbc.sql("select estado, nombre_publico, permiso_evidencia from crm.testimonio where id = ?").param(con)
                .query((rs, i) -> rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3)).single();
        assertThat(fila).startsWith("CON_PERMISO|Ana Pérez|").contains("version_pregunta");
        assertThat(jdbc.sql("select nombre_publico from crm.testimonio where id = ?").param(anonimo).query(String.class).optional()).isEmpty();
        long antes = jdbc.sql("select revision from crm.testimonio where id = ?").param(con).query(Long.class).single();
        entregar(permiso("c-1", RENASER, "CON_NOMBRE", "Ana Pérez")).andExpect(status().isOk());
        assertThat(jdbc.sql("select revision from crm.testimonio where id = ?").param(con).query(Long.class).single()).as("repetirlo no cambia nada").isEqualTo(antes);
    }

    @Test
    @DisplayName("un permiso sin evidencia o con nombre faltante es 422 y no guarda nada")
    void permisoInvalido() throws Exception {
        entregar(resumen("c-1", RENASER, "Hola")).andExpect(status().isCreated());
        entregar("{\"tipo\":\"PERMISO\",\"conversacion_ref\":\"c-1\",\"referencia\":\"leccion:1\",\"account_id\":\"" + CUENTA + "\",\"marca_id\":\"" + RENASER
                + "\",\"permiso\":\"ANONIMO\"}").andExpect(status().isUnprocessableContent());
        entregar(permiso("c-1", RENASER, "CON_NOMBRE", null)).andExpect(status().isUnprocessableContent());
        assertThat(jdbc.sql("select permiso from crm.testimonio").query(String.class).optional()).isEmpty();
    }

    @Test
    @DisplayName("el banco por defecto lista solo los que tienen permiso, filtra por marca, no lleva teléfonos y el filtro sin permiso exige poder verlos")
    void bancoFiltrado() throws Exception {
        conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana Pérez");
        conPermiso("c-2", RENASER, "ANONIMO", null);
        conPermiso("c-3", OTRA, "CON_NOMBRE", "Otra Marca");
        entregar(resumen("c-4", RENASER, "Sin permiso todavía")).andExpect(status().isCreated());
        entregar(permiso("c-5", RENASER, "SIN_PERMISO", null).replace(",\"evidencia\":" + EVIDENCIA, ",\"evidencia\":" + EVIDENCIA)).andExpect(status().is2xxSuccessful());

        JsonNode todos = banco("");
        assertThat(todos.path("puedeVerSinPermiso").asBoolean()).isFalse();
        assertThat(todos.path("items")).hasSize(3);
        JsonNode deRenaser = banco("?marcaId=" + RENASER);
        assertThat(deRenaser.path("items")).hasSize(2);
        for (JsonNode t : deRenaser.path("items")) {
            assertThat(t.path("marcaId").asString()).isEqualTo(RENASER.toString());
            assertThat(t.path("permiso").asString()).isIn("CON_NOMBRE", "ANONIMO");
            if (t.path("permiso").asString().equals("ANONIMO")) {
                assertThat(t.hasNonNull("nombrePublico")).isFalse();
            }
        }
        // La referencia de la conversación no sale. Se busca entre comillas: suelta, «c-1» aparece al azar dentro de un UUID (I-009).
        assertThat(deRenaser.toString()).doesNotContain("telefono").doesNotContain("+51").doesNotContain("\"c-1\"");
        mvc.perform(get("/api/admin/testimonios?permiso=SIN_PERMISO")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/testimonios?permiso=TODOS")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("el video acepta mp4 y 3gp hasta 16 MB, rechaza 16 MB + 1 y otros tipos, y exige permiso")
    void subirVideo() throws Exception {
        UUID id = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana");
        subir(id, "video/mp4", new byte[16 * 1024 * 1024]).andExpect(status().isOk());
        subir(id, "video/3gpp", new byte[1024]).andExpect(status().isOk());
        subir(id, "video/mp4", new byte[16 * 1024 * 1024 + 1]).andExpect(status().isUnprocessableContent());
        subir(id, "application/pdf", new byte[1024]).andExpect(status().is4xxClientError());
        assertThat(jdbc.sql("select estado from crm.testimonio where id = ?").param(id).query(String.class).single()).isEqualTo("CON_ARCHIVO");

        entregar(resumen("c-2", RENASER, "Sin permiso")).andExpect(status().isCreated());
        UUID sin = jdbc.sql("select id from crm.testimonio where conversacion_ref = 'c-2'").query(UUID.class).single();
        subir(sin, "video/mp4", new byte[1024]).andExpect(status().isConflict());
        subir(Uuid7.nuevo(), "video/mp4", new byte[1024]).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el enlace del archivo vence a los 15 minutos, alterado da 404 y sin archivo o revocado no se entrega")
    void enlaceFirmado() throws Exception {
        UUID id = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana");
        mvc.perform(get("/api/admin/testimonios/" + id + "/archivo")).andExpect(status().isNotFound());
        subir(id, "video/mp4", new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p'}).andExpect(status().isOk());
        JsonNode r = json.readTree(mvc.perform(get("/api/admin/testimonios/" + id + "/archivo")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        String url = r.path("url").asString();
        assertThat(Instant.parse(r.path("venceEn").asString())).isBetween(Instant.now().plusSeconds(14 * 60), Instant.now().plusSeconds(16 * 60));
        String ruta = url.substring(url.indexOf("/archivos/"));
        mvc.perform(get(java.net.URI.create(ruta))).andExpect(status().isOk());
        mvc.perform(get(java.net.URI.create(ruta.replaceAll("firma=[0-9a-f]", "firma=z")))).andExpect(status().isNotFound());
        mvc.perform(get(java.net.URI.create(ruta.replace("video%2Fmp4", "video%2F3gpp")))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("revocar oculta el testimonio, fija el borrado a 7 días y repetirlo no cambia nada")
    void revocar() throws Exception {
        UUID id = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana");
        subir(id, "video/mp4", new byte[1024]).andExpect(status().isOk());
        entregar("{\"tipo\":\"REVOCACION\",\"conversacion_ref\":\"c-1\",\"referencia\":\"leccion:1\",\"account_id\":\"" + CUENTA + "\",\"marca_id\":\"" + RENASER + "\"}")
                .andExpect(status().isOk());
        var fila = jdbc.sql("select estado, revoca_en, borrar_archivo_antes_de, nombre_publico from crm.testimonio where id = ?").param(id)
                .query((rs, i) -> new Object[]{rs.getString(1), rs.getTimestamp(2), rs.getTimestamp(3), rs.getString(4)}).single();
        assertThat(fila[0]).isEqualTo("REVOCADO");
        assertThat(((java.sql.Timestamp) fila[2]).toInstant()).isEqualTo(((java.sql.Timestamp) fila[1]).toInstant().plusSeconds(7 * 86400));
        assertThat(fila[3]).as("al revocar no queda el nombre").isNull();
        assertThat(banco("").path("items")).isEmpty();
        mvc.perform(get("/api/admin/testimonios/" + id)).andExpect(status().isNotFound());
        subir(id, "video/mp4", new byte[1024]).andExpect(status().isConflict());
        mvc.perform(post("/api/admin/testimonios/" + id + "/revocar")).andExpect(status().isOk());
        long tras = jdbc.sql("select revision from crm.testimonio where id = ?").param(id).query(Long.class).single();
        mvc.perform(post("/api/admin/testimonios/" + id + "/revocar")).andExpect(status().isOk());
        assertThat(jdbc.sql("select revision from crm.testimonio where id = ?").param(id).query(Long.class).single()).as("revocar dos veces no cambia nada").isEqualTo(tras);
    }

    @Test
    @DisplayName("si quien dio permiso y subió su video dice después «no», el video se borra a los 7 días como en una revocación")
    void sinPermisoConVideoGuardado() throws Exception {
        UUID id = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana");
        subir(id, "video/mp4", new byte[]{1, 2, 3}).andExpect(status().isOk());
        String clave = jdbc.sql("select archivo_clave from crm.testimonio where id = ?").param(id).query(String.class).single();

        entregar(permiso("c-1", RENASER, "SIN_PERMISO", null)).andExpect(status().isOk());

        var fila = jdbc.sql("select estado, nombre_publico, revoca_en, borrar_archivo_antes_de from crm.testimonio where id = ?").param(id)
                .query((rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getTimestamp(3), rs.getTimestamp(4)}).single();
        assertThat(fila[0]).isEqualTo("REVOCADO");
        assertThat(fila[1]).isNull();
        assertThat(((java.sql.Timestamp) fila[3]).toInstant()).isEqualTo(((java.sql.Timestamp) fila[2]).toInstant().plusSeconds(7 * 86400));
        assertThat(banco("").path("items")).isEmpty();
        assertThat(tarea.borrarVencidos(Instant.now().plusSeconds(8 * 86400))).isEqualTo(1);
        assertThatThrownBy(() -> almacen.leer(clave)).isInstanceOf(AlmacenDeArchivos.AlmacenNoDisponibleException.class);
    }

    @Test
    @DisplayName("un permiso sin la versión de la pregunta en su evidencia se rechaza")
    void permisoSinVersionDePregunta() throws Exception {
        entregar(resumen("c-1", RENASER, "Me sirvió")).andExpect(status().isCreated());
        entregar(permiso("c-1", RENASER, "ANONIMO", null).replace("\"version_pregunta\":\"v1\",", ""))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("el archivo de un revocado se borra al cumplirse los 7 días, una sola vez; los demás no se tocan")
    void borradoTrasRevocar() throws Exception {
        UUID revocado = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana");
        UUID vigente = conPermiso("c-2", RENASER, "CON_NOMBRE", "Luis");
        subir(revocado, "video/mp4", new byte[]{1, 2, 3}).andExpect(status().isOk());
        subir(vigente, "video/mp4", new byte[]{4, 5, 6}).andExpect(status().isOk());
        String claveRevocado = jdbc.sql("select archivo_clave from crm.testimonio where id = ?").param(revocado).query(String.class).single();
        String claveVigente = jdbc.sql("select archivo_clave from crm.testimonio where id = ?").param(vigente).query(String.class).single();
        mvc.perform(post("/api/admin/testimonios/" + revocado + "/revocar")).andExpect(status().isOk());

        assertThat(tarea.borrarVencidos(Instant.now().plusSeconds(6 * 86400))).as("a los 6 días todavía no").isZero();
        assertThat(almacen.leer(claveRevocado)).hasSize(3);
        assertThat(tarea.borrarVencidos(Instant.now().plusSeconds(8 * 86400))).isEqualTo(1);
        assertThat(tarea.borrarVencidos(Instant.now().plusSeconds(8 * 86400))).as("una segunda pasada ya no lo encuentra").isZero();
        assertThatThrownBy(() -> almacen.leer(claveRevocado)).isInstanceOf(AlmacenDeArchivos.AlmacenNoDisponibleException.class);
        assertThat(almacen.leer(claveVigente)).hasSize(3);
        assertThat(jdbc.sql("select archivo_clave from crm.testimonio where id = ?").param(revocado).query(String.class).optional()).isEmpty();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'TESTIMONIO_ARCHIVO_BORRADO'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("la transcripción manual exige la revisión vista")
    void transcripcion() throws Exception {
        UUID id = conPermiso("c-1", RENASER, "CON_NOMBRE", "Ana");
        long revision = jdbc.sql("select revision from crm.testimonio where id = ?").param(id).query(Long.class).single();
        mvc.perform(put("/api/admin/testimonios/" + id + "/transcripcion").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola\",\"expectedRevision\":" + (revision - 1) + "}")).andExpect(status().isConflict());
        JsonNode ok = json.readTree(mvc.perform(put("/api/admin/testimonios/" + id + "/transcripcion").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola\",\"expectedRevision\":" + revision + "}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(ok.path("transcripcion").asString()).isEqualTo("Hola");
    }

    private JsonNode marca() throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/marcas/" + RENASER)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions editarMarca(String extra) throws Exception {
        return mvc.perform(put("/api/admin/marcas/" + RENASER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Paraíso Renaser\",\"iniciales\":\"PR\",\"color\":\"#0f766e\"" + extra + "}"));
    }

    private JsonNode feedDeLaMarca() throws Exception {
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, RENASER).update();
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode item : pagina.path("items")) if (item.path("external_entity").asString().equals("marca:" + RENASER)) ultimo = item;
        return ultimo;
    }

    @Test
    @DisplayName("los interruptores de la marca nacen apagados con 30 y 60 minutos; cambiarlos se valida y facts.testimonios solo aparece al encender")
    void interruptoresDeLaMarca() throws Exception {
        JsonNode inicial = marca();
        assertThat(inicial.path("pedirTestimonios").asBoolean()).isFalse();
        assertThat(inicial.path("minutosRecordatorio").asInt()).isEqualTo(30);
        assertThat(inicial.path("minutosAviso").asInt()).isEqualTo(60);
        jdbc.sql("delete from crm.conversacion_publicacion").update();
        JsonNode antes = feedDeLaMarca();
        if (antes != null) {
            assertThat(antes.toString()).doesNotContain("testimonios");
        }

        editarMarca(",\"pedirTestimonios\":true,\"minutosRecordatorio\":20,\"minutosAviso\":45").andExpect(status().isOk());
        JsonNode cambiada = marca();
        assertThat(cambiada.path("pedirTestimonios").asBoolean()).isTrue();
        assertThat(cambiada.path("minutosRecordatorio").asInt()).isEqualTo(20);
        assertThat(cambiada.path("minutosAviso").asInt()).isEqualTo(45);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'TESTIMONIOS_MARCA_CAMBIADO'").query(Long.class).single()).isEqualTo(1);
        JsonNode feed = feedDeLaMarca();
        assertThat(feed.toString()).contains("testimonios").doesNotContain("telefono");

        editarMarca(",\"minutosRecordatorio\":60,\"minutosAviso\":60").andExpect(status().isUnprocessableContent());
        editarMarca(",\"minutosRecordatorio\":0").andExpect(status().isUnprocessableContent());
        editarMarca(",\"minutosAviso\":121").andExpect(status().isUnprocessableContent());
        assertThat(marca().path("minutosAviso").asInt()).as("lo inválido no cambia nada").isEqualTo(45);
        editarMarca("").andExpect(status().isOk());
        assertThat(marca().path("pedirTestimonios").asBoolean()).as("sin el campo no se toca").isTrue();
    }
}
