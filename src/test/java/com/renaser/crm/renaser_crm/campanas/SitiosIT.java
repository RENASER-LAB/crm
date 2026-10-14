package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.MediaType;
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

    @Test
    void elRecorridoEnLaLandingSeCuentaPorVisitaVarianteYVersion() throws Exception {
        crearSemana("semana-recorrido");
        UUID campana = crearCampana(semana.getId(), "Riqueza", dia(16).getId());
        UUID a = crearVariante(campana, "Generador A");
        UUID b = crearVariante(campana, "Generador B");
        String codA = leer("/api/admin/variantes/" + a).get("codigo").asString();
        String codB = leer("/api/admin/variantes/" + b).get("codigo").asString();
        byte[] sitio = zip(Map.of("index.html", LANDING, "registro/index.html", REGISTRO));
        subirSitio(a, 1, sitio).andExpect(status().isCreated());
        subirSitio(a, 2, sitio).andExpect(status().isCreated());
        subirSitio(b, 1, sitio).andExpect(status().isCreated());
        String v1 = UUID.randomUUID().toString(), v2 = UUID.randomUUID().toString(), v3 = UUID.randomUUID().toString();

        etapa(codA, 1, v1, "Entro", 1, "entro").andExpect(status().isNoContent());
        etapa(codA, 1, v1, "Vio_Precios", 2, "seccion:planes").andExpect(status().isNoContent());
        etapa(codA, 1, v1, "Entro", 1, "entro").andExpect(status().isNoContent()); // repetida: no cuenta otra vez
        etapa(codA, 1, v2, "Entro", 1, "entro").andExpect(status().isNoContent());
        etapa(codA, 2, v3, "Entro", 1, "entro").andExpect(status().isNoContent());
        etapa(codA, 2, v3, "Vio_Precios", 2, "seccion:planes").andExpect(status().isNoContent());
        etapa(codA, 2, v3, "Se_Registro", 3, "registro").andExpect(status().isNoContent());
        etapa(codB, 1, v1, "Entro", 1, "entro").andExpect(status().isNoContent());

        // Lo que no es de una landing del CRM o viene mal no se guarda.
        etapa(codA, 9, v1, "Entro", 1, "entro").andExpect(status().isNotFound());
        etapa("zzzzzzzz", 1, v1, "Entro", 1, "entro").andExpect(status().isNotFound());
        etapa(codA, 1, "no-es-uuid", "Entro", 1, "entro").andExpect(status().isBadRequest());
        etapa(codA, 1, v1, "Entro", 1, "salio").andExpect(status().isBadRequest());
        etapa(codA, 1, v1, "Entro", 8, "entro").andExpect(status().isBadRequest());
        mvc.perform(post("/l/" + codA + "/etapas").contentType(MediaType.TEXT_PLAIN).content("no es json"))
                .andExpect(status().isBadRequest());
        // Una visita no manda más de 7 etapas.
        String v4 = UUID.randomUUID().toString();
        for (int i = 1; i <= 9; i++) {
            etapa(codB, 1, v4, "Paso_" + i, Math.min(i, 7), "paso:" + i).andExpect(status().isNoContent());
        }
        assertThat(jdbc.sql("select count(*) from crm.campana_etapa where visita = :v").param("v", UUID.fromString(v4))
                .query(Long.class).single()).isEqualTo(7);

        JsonNode r = leer("/api/admin/campanas/" + campana + "/recorrido");
        assertThat(r.get("visitas").asLong()).isEqualTo(4);
        assertThat(r.get("etapas").get(0).get("evento").asString()).isEqualTo("Etapa_Prueba_Entro");
        assertThat(r.get("etapas").get(0).get("personas").asLong()).isEqualTo(3);
        JsonNode varA = r.get("porVariante").get(0);
        assertThat(varA.get("nombre").asString()).isEqualTo("Generador A");
        assertThat(varA.get("visitas").asLong()).isEqualTo(3);
        assertThat(varA.get("etapas").toString()).contains("\"nombre\":\"Vio precios\"", "\"personas\":2");
        assertThat(varA.get("porVersion").size()).isEqualTo(2);
        assertThat(varA.get("porVersion").get(0).get("visitas").asLong()).isEqualTo(2);
        assertThat(varA.get("porVersion").get(1).get("etapas").size()).isEqualTo(3);
        assertThat(r.get("porVariante").get(1).get("visitas").asLong()).isEqualTo(2);
    }

    private ResultActions etapa(String codigo, int version, String visita, String clave, int orden, String disparador)
            throws Exception {
        String nombre = clave.replace('_', ' ').replace("Vio Precios", "Vio precios");
        String cuerpo = "{\"v\":" + version + ",\"visita\":\"" + visita + "\",\"evento\":\"Etapa_Prueba_" + clave
                + "\",\"nombre\":\"" + nombre + "\",\"orden\":" + orden + ",\"disparador\":\"" + disparador
                + "\",\"utm\":{\"source\":\"facebook\",\"content\":\"anuncio-3\"}}";
        // Como lo manda navigator.sendBeacon: texto plano.
        return mvc.perform(post("/l/" + codigo + "/etapas").contentType("text/plain;charset=UTF-8").content(cuerpo));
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
