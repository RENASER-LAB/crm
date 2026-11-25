package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.material.aplicacion.GestionMaterial;
import com.renaser.crm.renaser_crm.material.aplicacion.GestionMaterial.Datos;
import com.renaser.crm.renaser_crm.material.aplicacion.GestionMaterial.Subida;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Spec 040, C-04: la biblioteca llega al bot en la publicación {@code marca:<id>} y el enlace firmado se pide a pedido. */
class MaterialParaElBotIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID OTRA_MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    static final byte[] PDF = "%PDF-1.7\nficha".getBytes(StandardCharsets.US_ASCII);

    @Autowired GestionMaterial gestion;

    @BeforeEach
    void limpio() {
        jdbc.sql("delete from crm.conversacion_publicacion").update();
        asignar(CUENTA, MARCA);
    }

    void asignar(UUID cuenta, UUID marca) {
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(cuenta).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)")
                .params(cuenta, marca).update();
    }

    JsonNode ultimaMarca() throws Exception {
        String entidad = "marca:" + MARCA;
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode item : pagina.path("items")) if (item.path("external_entity").asString().equals(entidad)) ultimo = item;
        return ultimo;
    }

    UUID pieza(TipoDeMaterial tipo, String nombre, String... palabras) {
        var subida = tipo == TipoDeMaterial.ENLACE ? null : new Subida("ficha.pdf", "application/pdf", PDF);
        return gestion.crear(MARCA, tipo, new Datos(nombre, "Descripción", List.of(palabras), "https://ejemplo.pe/guia"), subida, "PRUEBA").id();
    }

    @Test
    @DisplayName("sin piezas la publicación no trae material y su contenido no cambia; con piezas trae solo las activas, sin claves ni enlaces")
    void feedDeMaterial() throws Exception {
        JsonNode antes = ultimaMarca();
        assertThat(antes.path("content").path("facts").has("material")).isFalse();
        assertThat(antes.path("content").path("facts").has("texto_envio_material")).isFalse();
        assertThat(antes.path("revision").asLong()).isEqualTo(1);

        UUID ficha = pieza(TipoDeMaterial.PDF, "Ficha del lote", "ficha");
        UUID guia = pieza(TipoDeMaterial.ENLACE, "Guía en línea", "guia");
        UUID vieja = pieza(TipoDeMaterial.PDF, "Vieja", "vieja");
        gestion.desactivar(MARCA, vieja, "PRUEBA");
        jdbc.sql("insert into crm.biblioteca_ajuste (marca_id, max_imagen_mb, max_audio_mb, max_video_mb, max_pdf_mb, texto_envio,"
                + " actualizada_en) values (?, 5, 16, 16, 100, 'Te lo envío ahora', current_timestamp)").param(MARCA).update();

        JsonNode con = ultimaMarca();
        assertThat(con.path("revision").asLong()).isEqualTo(2);
        JsonNode material = con.path("content").path("facts").path("material");
        assertThat(material).hasSize(2);
        assertThat(material.valueStream().map(m -> m.path("id").asString()).toList()).containsExactlyInAnyOrder(ficha.toString(), guia.toString());
        JsonNode pdf = material.valueStream().filter(m -> m.path("id").asString().equals(ficha.toString())).findFirst().orElseThrow();
        assertThat(pdf.propertyNames()).containsExactlyInAnyOrder("id", "tipo", "nombre", "descripcion", "palabras", "mime", "bytes");
        assertThat(pdf.path("mime").asString()).isEqualTo("application/pdf");
        assertThat(pdf.path("bytes").asLong()).isEqualTo(PDF.length);
        assertThat(con.toString()).doesNotContain("marcas/").doesNotContain("ejemplo.pe").doesNotContain("archivo_clave");
        assertThat(con.path("content").path("facts").path("texto_envio_material").asString()).isEqualTo("Te lo envío ahora");

        // Desactivar una pieza la retira en la siguiente revisión; sin ninguna, vuelve el contenido de antes (mismo hash).
        gestion.desactivar(MARCA, ficha, "PRUEBA");
        assertThat(ultimaMarca().path("content").path("facts").path("material")).hasSize(1);
        gestion.desactivar(MARCA, guia, "PRUEBA");
        jdbc.sql("delete from crm.biblioteca_ajuste").update();
        JsonNode sin = ultimaMarca();
        assertThat(sin.path("content")).isEqualTo(antes.path("content"));
        assertThat(sin.path("content").path("facts").has("material")).isFalse();
    }

    @Test
    @DisplayName("el enlace dura 15 minutos, se sirve por la ruta pública firmada y un ENLACE vuelve sin firmar")
    void enlaceFirmado() throws Exception {
        UUID ficha = pieza(TipoDeMaterial.PDF, "Ficha del lote", "ficha");
        UUID guia = pieza(TipoDeMaterial.ENLACE, "Guía en línea", "guia");

        var respuesta = mvc.perform(get(BASE + "/material/" + ficha + "/enlace").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString())).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(respuesta.getHeader("Cache-Control")).contains("no-store");
        JsonNode e = json.readTree(respuesta.getContentAsString());
        assertThat(e.path("kind").asString()).isEqualTo("document");
        assertThat(e.path("mime").asString()).isEqualTo("application/pdf");
        assertThat(e.path("nombre").asString()).isEqualTo("ficha.pdf");
        Instant vence = Instant.parse(e.path("vence_en").asString());
        assertThat(Duration.between(reloj.instant(), vence)).isBetween(Duration.ofMinutes(14), Duration.ofMinutes(16));
        URI uri = new URI(e.path("enlace").asString());
        assertThat(uri.getPath()).isEqualTo("/archivos/bienvenida");
        // Meta descarga el archivo por esa ruta pública: la clave marcas/… la sirve la ruta firmada.
        var archivo = mvc.perform(get(uri)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(archivo.getContentAsByteArray()).isEqualTo(PDF);
        assertThat(archivo.getContentType()).isEqualTo("application/pdf");
        // Una firma cambiada no sirve.
        String firmado = uri.toString();
        String cambiado = firmado.substring(0, firmado.length() - 1) + (firmado.endsWith("a") ? "b" : "a");
        mvc.perform(get(new URI(cambiado))).andExpect(status().isNotFound());

        JsonNode enlace = json.readTree(mvc.perform(get(BASE + "/material/" + guia + "/enlace").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(enlace.path("kind").asString()).isEqualTo("link");
        assertThat(enlace.path("enlace").asString()).isEqualTo("https://ejemplo.pe/guia");
        assertThat(enlace.hasNonNull("mime")).isFalse();
    }

    @Test
    @DisplayName("pieza inactiva, inexistente o de otra marca, o un número de otra marca o sin marca: 404; sin permiso: 401 o 403")
    void noSeEntregaLoAjeno() throws Exception {
        UUID ficha = pieza(TipoDeMaterial.PDF, "Ficha", "ficha");
        String ruta = BASE + "/material/" + ficha + "/enlace";
        // Otra marca: el número de la credencial pasa a la otra marca y la pieza ya no le corresponde.
        asignar(CUENTA, OTRA_MARCA);
        mvc.perform(get(ruta).header("Authorization", "Bearer " + TOKEN).param("account_id", CUENTA.toString())).andExpect(status().isNotFound());
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        mvc.perform(get(ruta).header("Authorization", "Bearer " + TOKEN).param("account_id", CUENTA.toString())).andExpect(status().isNotFound());
        asignar(CUENTA, MARCA);
        mvc.perform(get(ruta).header("Authorization", "Bearer " + TOKEN).param("account_id", CUENTA.toString())).andExpect(status().isOk());
        gestion.desactivar(MARCA, ficha, "PRUEBA");
        mvc.perform(get(ruta).header("Authorization", "Bearer " + TOKEN).param("account_id", CUENTA.toString())).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/material/" + UUID.randomUUID() + "/enlace").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString())).andExpect(status().isNotFound());
        mvc.perform(get(ruta).param("account_id", CUENTA.toString())).andExpect(status().isUnauthorized());
        mvc.perform(get(ruta).header("Authorization", "Bearer " + TOKEN_LECTURA).param("account_id", CUENTA.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization", "Bearer " + TOKEN).param("account_id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
    }
}
