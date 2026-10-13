package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

/** Sitios del generador de landings (specs/010): subir el zip, revisarlo, aprobarlo y servirlo en /l/<código>/. */
class SitiosIT extends PruebaDeCampanas {

    private static final String LANDING = "<!doctype html><html lang=\"es\"><head><title>Riqueza con Propósito</title>"
            + "<link rel=\"stylesheet\" href=\"/l/COD/v1/_astro/estilo.css\"></head><body><h1>Riqueza con Propósito</h1>"
            + "<p>Miércoles 16 de septiembre, 7:00 p. m.</p><a href=\"/l/COD/v1/registro/\">Quiero asistir</a></body></html>";
    private static final String REGISTRO = "<!doctype html><html lang=\"es\"><body><form>"
            + "<label for=\"n\">Nombre completo</label><input id=\"n\" name=\"nombre\" type=\"text\">"
            + "<label for=\"t\">WhatsApp</label><input id=\"t\" name=\"telefono\" type=\"tel\">"
            + "<button type=\"submit\">Enviar</button></form></body></html>";

    @Test
    void unSitioSeSubeSeRevisaSeApruebaYSeSirveEnSuDominio() throws Exception {
        crearSemana("semana-sitio");
        UUID campana = crearCampana(semana.getId(), "Riqueza", dia(16).getId());
        UUID variante = crearVariante(campana, "Generador");
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        byte[] zip = zip(Map.of(
                "zz-evento/index.html", LANDING.replace("COD", codigo),
                "zz-evento/registro/index.html", REGISTRO,
                "zz-evento/gracias/index.html", "<!doctype html><html><body><h1>Gracias</h1></body></html>",
                "zz-evento/_astro/estilo.css", "body{color:red}"));

        // Compilado para otro número de versión: se rechaza, para que el generador vuelva a compilar.
        subirSitio(variante, 2, zip).andExpect(status().isConflict());
        JsonNode detalle = json(subirSitio(variante, 1, zip).andExpect(status().isCreated()));
        assertThat(detalle.get("versiones").get(0).get("sitio").asBoolean()).isTrue();
        assertThat(detalle.get("versiones").get(0).get("url").asString()).isEqualTo("/l/" + codigo + "/v1/?rn_vista=1");
        // Se revisó con las páginas juntas: el formulario está en registro/ y no falta nada.
        assertThat(detalle.get("revision").get("hallazgos").toString()).doesNotContain("FORMULARIO_INCOMPLETO");

        // Antes de aprobar, /l/<código>/ no lleva a ningún lado; la versión sí se ve (vista previa), sin indexar.
        mvc.perform(get("/l/" + codigo + "/")).andExpect(status().isNotFound());
        mvc.perform(get("/l/" + codigo + "/v1/")).andExpect(status().isOk()).andExpect(header().string("X-Robots-Tag", "noindex"));

        postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.urlPublica").value("/l/" + codigo + "/"));

        mvc.perform(get("/l/" + codigo + "/").queryParam("utm_source", "facebook"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/l/" + codigo + "/v1/?utm_source=facebook"));
        mvc.perform(get("/l/" + codigo + "/v1/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("Riqueza con Propósito")))
                .andExpect(header().doesNotExist("X-Robots-Tag"));
        mvc.perform(get("/l/" + codigo + "/v1/_astro/estilo.css"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(header().string("Cache-Control", containsString("immutable")));
        mvc.perform(get("/l/" + codigo + "/v1/registro/")).andExpect(content().string(containsString("WhatsApp")));
        // Sin barra final, la página la agrega (las rutas relativas dependen de eso).
        mvc.perform(get("/l/" + codigo + "/v1/gracias")).andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/l/" + codigo + "/v1/gracias/"));
        mvc.perform(get("/l/" + codigo + "/v1")).andExpect(status().isMovedPermanently());
        mvc.perform(get("/l/" + codigo + "/v1/no-existe.css")).andExpect(status().isNotFound());
        mvc.perform(get("/l/" + codigo + "/v9/")).andExpect(status().isNotFound());
        mvc.perform(get("/l/noexiste/v1/")).andExpect(status().isNotFound());

        // Un sitio no se descarga como HTML suelto: se publica.
        mvc.perform(get("/api/admin/variantes/" + variante + "/html-final")).andExpect(status().isConflict());
        // La vista previa de la consola es un marco con la versión servida en modo vista previa.
        mvc.perform(get("/api/admin/variantes/" + variante + "/versiones/1/vista-previa"))
                .andExpect(content().string(containsString("/l/" + codigo + "/v1/?rn_vista=1")));
    }

    /** Campaña sin día propio (todo el evento) y una landing de una sola sesión: su registro manda esa fecha. */
    @Test
    void unSitioDeUnaSesionNoNecesitaSelectorDeFecha() throws Exception {
        crearSemana("semana-una-sesion");
        UUID variante = crearVariante(crearCampana(semana.getId(), "Toda la semana", null), "Generador");
        JsonNode detalle = json(subirSitio(variante, 1, zip(Map.of("index.html", LANDING, "registro/index.html", REGISTRO)))
                .andExpect(status().isCreated()));
        assertThat(detalle.get("revision").get("hallazgos").toString()).doesNotContain("FORMULARIO_INCOMPLETO");
        // Sin nombre ni WhatsApp, sí bloquea.
        JsonNode sinCampos = json(subirSitio(variante, 2, zip(Map.of("index.html", LANDING))).andExpect(status().isCreated()));
        assertThat(sinCampos.get("revision").get("hallazgos").toString()).contains("FORMULARIO_INCOMPLETO");
    }

    @Test
    void unZipQueNoEsUnSitioSeRechaza() throws Exception {
        crearSemana("semana-zip");
        UUID variante = crearVariante(crearCampana(semana.getId(), "Riqueza", dia(16).getId()), "Generador");
        subirSitio(variante, 1, zip(Map.of("leeme.txt", "hola"))).andExpect(status().isUnsupportedMediaType());
        subirSitio(variante, 1, zip(Map.of("index.html", LANDING, "programa.exe", "MZ"))).andExpect(status().isUnsupportedMediaType());
        subirSitio(variante, 1, zip(Map.of("index.html", LANDING, "../fuera.html", "x"))).andExpect(status().isUnsupportedMediaType());
        subirSitio(variante, 1, "no es un zip".getBytes(StandardCharsets.UTF_8)).andExpect(status().isUnsupportedMediaType());
        assertThat(leer("/api/admin/variantes/" + variante).get("versiones").size()).isZero();
    }

    private ResultActions subirSitio(UUID variante, int numero, byte[] zip) throws Exception {
        return mvc.perform(multipart("/api/admin/variantes/" + variante + "/sitios")
                .file(new MockMultipartFile("archivo", "sitio.zip", "application/zip", zip))
                .param("numero", String.valueOf(numero)));
    }

    private static byte[] zip(Map<String, String> archivos) throws Exception {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(salida)) {
            for (Map.Entry<String, String> a : new LinkedHashMap<>(archivos).entrySet()) {
                z.putNextEntry(new ZipEntry(a.getKey()));
                z.write(a.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return salida.toByteArray();
    }
}
