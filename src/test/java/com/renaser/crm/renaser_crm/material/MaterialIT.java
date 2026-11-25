package com.renaser.crm.renaser_crm.material;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 040, C-03: la biblioteca de material de una marca, de punta a punta en H2. */
class MaterialIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final String BASE = "/api/admin/marcas/" + MARCA + "/material";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0};
    static final byte[] PDF = "%PDF-1.7\ncontenido".getBytes(StandardCharsets.US_ASCII);

    @Autowired ObjectMapper json;
    @MockitoSpyBean AlmacenDeArchivos almacen;

    private JsonNode subir(String tipo, String nombre, String mime, byte[] bytes, int estado, String... palabras) throws Exception {
        var req = multipart(BASE).file(new MockMultipartFile("archivo", "pieza.bin", mime, bytes))
                .param("tipo", tipo).param("nombre", nombre).param("descripcion", "Descripción corta");
        for (String p : palabras) req.param("palabras", p);
        return json.readTree(mvc.perform(req).andExpect(status().is(estado)).andReturn().getResponse().getContentAsString());
    }

    private long piezas() {
        return jdbc.sql("select count(*) from crm.material").query(Long.class).single();
    }

    @Test
    @DisplayName("alta de cada tipo: archivo guardado en el almacén con clave nueva, palabras limpias, auditoría y vista previa con su tipo")
    void altaDeCadaTipo() throws Exception {
        JsonNode pdf = subir("PDF", "Ficha del lote", "application/pdf", PDF, 201, "ficha", "Ficha ", "lote técnico");
        assertThat(pdf.get("palabras")).hasSize(2);
        assertThat(pdf.get("activo").asBoolean()).isTrue();
        assertThat(pdf.get("mime").asText()).isEqualTo("application/pdf");
        String clave = jdbc.sql("select archivo_clave from crm.material where id = ?").param(UUID.fromString(pdf.get("id").asText()))
                .query(String.class).single();
        assertThat(clave).startsWith("marcas/" + MARCA + "/material/");
        assertThat(almacen.leer(clave)).isEqualTo(PDF);
        subir("IMAGEN", "Foto", "image/png", PNG, 201);
        subir("VIDEO", "Video", "video/mp4", new byte[] {0, 0, 0, 1}, 201);
        subir("AUDIO", "Audio", "audio/ogg", new byte[] {1, 2, 3}, 201);
        JsonNode enlace = json.readTree(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"ENLACE\",\"nombre\":\"Guía en línea\",\"palabras\":[\"guia\"],\"enlaceUrl\":\"https://ejemplo.pe/guia\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(enlace.get("enlaceUrl").asText()).isEqualTo("https://ejemplo.pe/guia");
        assertThat(enlace.hasNonNull("mime")).isFalse();
        assertThat(piezas()).isEqualTo(5);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'MATERIAL_CREADO'").query(Long.class).single()).isEqualTo(5);
        var vista = mvc.perform(get(BASE + "/" + pdf.get("id").asText() + "/archivo")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(vista.getContentType()).isEqualTo("application/pdf");
        assertThat(vista.getHeader("Cache-Control")).contains("no-store");
        mvc.perform(get(BASE + "/" + enlace.get("id").asText() + "/archivo")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("formato, firma o tamaño malos dan 400 archivo_invalido sin guardar nada; un enlace con http o un nombre vacío, 422")
    void rechazos() throws Exception {
        assertThat(subir("PDF", "Falso", "application/pdf", "<html>".getBytes(StandardCharsets.US_ASCII), 400).get("code").asText())
                .isEqualTo("archivo_invalido");
        assertThat(subir("IMAGEN", "Gif", "image/gif", PNG, 400).get("code").asText()).isEqualTo("archivo_invalido");
        assertThat(subir("IMAGEN", "Grande", "image/png", new byte[6 * 1024 * 1024], 400).get("message").asText()).contains("5 MB");
        // Un tope de la marca más bajo que el techo manda.
        mvc.perform(put("/api/admin/marcas/" + MARCA + "/biblioteca/ajustes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxImagenMb\":2}")).andExpect(status().isOk());
        byte[] tresMb = new byte[3 * 1024 * 1024];
        System.arraycopy(PNG, 0, tresMb, 0, PNG.length);
        assertThat(subir("IMAGEN", "De tres", "image/png", tresMb, 400).get("message").asText()).contains("2 MB");
        assertThat(piezas()).isZero();
        assertThat(subir("PDF", "  ", "application/pdf", PDF, 422).get("code").asText()).isEqualTo("material_invalido");
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"ENLACE\",\"nombre\":\"x\",\"enlaceUrl\":\"http://inseguro.pe\"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"ENLACE\",\"nombre\":\"x\",\"palabras\":[\"a\"],\"enlaceUrl\":\"https://ok.pe/x\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("almacén caído: 502 almacen_no_disponible y la base no se toca")
    void almacenCaido() throws Exception {
        doThrow(new AlmacenDeArchivos.AlmacenNoDisponibleException("caído", new RuntimeException())).when(almacen)
                .guardar(anyString(), any(), anyString());
        JsonNode r = subir("PDF", "Ficha", "application/pdf", PDF, 502);
        assertThat(r.get("code").asText()).isEqualTo("almacen_no_disponible");
        assertThat(piezas()).isZero();
    }

    @Test
    @DisplayName("reemplazar el archivo guarda otro con clave nueva y conserva el anterior; editar, desactivar y reactivar")
    void editarYReemplazar() throws Exception {
        JsonNode m = subir("PDF", "Ficha", "application/pdf", PDF, 201, "ficha");
        UUID id = UUID.fromString(m.get("id").asText());
        String vieja = jdbc.sql("select archivo_clave from crm.material where id = ?").param(id).query(String.class).single();
        byte[] otro = "%PDF-1.4\notro".getBytes(StandardCharsets.US_ASCII);
        mvc.perform(multipart(HttpMethodPut(), BASE + "/" + id).file(new MockMultipartFile("archivo", "v2.pdf", "application/pdf", otro))
                .param("nombre", "Ficha v2").param("palabras", "ficha", "lote")).andExpect(status().isOk());
        String nueva = jdbc.sql("select archivo_clave from crm.material where id = ?").param(id).query(String.class).single();
        assertThat(nueva).isNotEqualTo(vieja);
        assertThat(almacen.leer(vieja)).isEqualTo(PDF);
        assertThat(almacen.leer(nueva)).isEqualTo(otro);
        assertThat(jdbc.sql("select nombre from crm.material where id = ?").param(id).query(String.class).single()).isEqualTo("Ficha v2");
        // Solo metadatos: el archivo no cambia.
        mvc.perform(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Ficha v3\"}")).andExpect(status().isOk());
        assertThat(jdbc.sql("select archivo_clave from crm.material where id = ?").param(id).query(String.class).single()).isEqualTo(nueva);

        mvc.perform(post(BASE + "/" + id + "/desactivar")).andExpect(status().isOk());
        assertThat(jdbc.sql("select activo from crm.material where id = ?").param(id).query(Boolean.class).single()).isFalse();
        mvc.perform(post(BASE + "/" + id + "/activar")).andExpect(status().isOk());
        assertThat(jdbc.sql("select activo from crm.material where id = ?").param(id).query(Boolean.class).single()).isTrue();
        for (String a : new String[] {"MATERIAL_ACTUALIZADO", "MATERIAL_ARCHIVO_CAMBIADO", "MATERIAL_DESACTIVADO", "MATERIAL_ACTIVADO"}) {
            assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = ?").param(a).query(Long.class).single()).as(a).isPositive();
        }
        mvc.perform(post(BASE + "/" + UUID.randomUUID() + "/activar")).andExpect(status().isNotFound());
    }

    private static org.springframework.http.HttpMethod HttpMethodPut() {
        return org.springframework.http.HttpMethod.PUT;
    }

    @Test
    @DisplayName("la lista filtra por tipo, estado y texto (nombre, descripción, palabras) y pagina")
    void filtros() throws Exception {
        subir("PDF", "Ficha del lote", "application/pdf", PDF, 201, "ficha");
        JsonNode b = subir("PDF", "Catálogo", "application/pdf", PDF, 201, "precios");
        subir("IMAGEN", "Foto del terreno", "image/png", PNG, 201, "terreno");
        mvc.perform(post(BASE + "/" + b.get("id").asText() + "/desactivar")).andExpect(status().isOk());
        assertThat(lista("").get("total").asInt()).isEqualTo(3);
        assertThat(lista("tipo=PDF").get("total").asInt()).isEqualTo(2);
        assertThat(lista("estado=INACTIVA").get("total").asInt()).isEqualTo(1);
        assertThat(lista("estado=ACTIVA&tipo=PDF").get("items").get(0).get("nombre").asText()).isEqualTo("Ficha del lote");
        assertThat(lista("q=CATALOGO").get("total").asInt()).as("sin tildes ni mayúsculas").isEqualTo(1);
        assertThat(lista("q=terreno").get("total").asInt()).as("por palabra clave").isEqualTo(1);
        assertThat(lista("q=descripcion").get("total").asInt()).as("por descripción").isEqualTo(3);
        mvc.perform(get(BASE + "?estado=otra")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/admin/marcas/" + UUID.randomUUID() + "/material")).andExpect(status().isNotFound());
    }

    private JsonNode lista(String query) throws Exception {
        return json.readTree(mvc.perform(get(BASE + "?" + query)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("una marca archivada no admite cambios (409 marca_archivada) pero se sigue leyendo")
    void marcaArchivada() throws Exception {
        JsonNode m = subir("PDF", "Ficha", "application/pdf", PDF, 201);
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(MARCA).update();
        assertThat(subir("PDF", "Otra", "application/pdf", PDF, 409).get("code").asText()).isEqualTo("marca_archivada");
        mvc.perform(post(BASE + "/" + m.get("id").asText() + "/desactivar")).andExpect(status().isConflict());
        mvc.perform(put("/api/admin/marcas/" + MARCA + "/biblioteca/ajustes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxPdfMb\":10}")).andExpect(status().isConflict());
        mvc.perform(get(BASE)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("los topes por marca van de 1 al techo de WhatsApp: pasarse es 422; la línea antes de enviar se guarda y se audita")
    void ajustes() throws Exception {
        String url = "/api/admin/marcas/" + MARCA + "/biblioteca/ajustes";
        JsonNode inicial = json.readTree(mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(inicial.get("maxImagenMb").asInt()).isEqualTo(5);
        assertThat(inicial.get("maxPdfMb").asInt()).isEqualTo(100);
        assertThat(inicial.get("techos").get("VIDEO").asInt()).isEqualTo(16);
        assertThat(inicial.hasNonNull("textoEnvio")).isFalse();
        for (String malo : new String[] {"{\"maxImagenMb\":6}", "{\"maxAudioMb\":17}", "{\"maxPdfMb\":101}", "{\"maxVideoMb\":0}"}) {
            JsonNode r = json.readTree(mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(malo))
                    .andExpect(status().isUnprocessableContent()).andReturn().getResponse().getContentAsString());
            assertThat(r.get("code").asText()).isEqualTo("ajustes_invalidos");
        }
        JsonNode ok = json.readTree(mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxPdfMb\":10,\"textoEnvio\":\"Te lo envío ahora\"}")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(ok.get("maxPdfMb").asInt()).isEqualTo(10);
        assertThat(ok.get("textoEnvio").asText()).isEqualTo("Te lo envío ahora");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'BIBLIOTECA_AJUSTES_ACTUALIZADOS'").query(Long.class)
                .single()).isEqualTo(1);
        mvc.perform(get("/api/admin/marcas/" + UUID.randomUUID() + "/biblioteca/ajustes")).andExpect(status().isNotFound());
    }
}
