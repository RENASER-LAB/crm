package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

/**
 * La «Ruta URL» de cada landing, como en Systeme.io: {@code https://<subdominio de landings>/<ruta>}. Caddy reescribe
 * {@code /<ruta>/…} del subdominio a {@code /l/ruta/<ruta>/…}; aquí se pide ya reescrito, con el Host del subdominio.
 */
@TestPropertySource(properties = {
        "renaser.campanas.dominio-landings=https://Eventos.Prueba/",
        "renaser.campanas.raiz-landings=https://www.prueba",
        "renaser.campanas.otros-dominios-landings= Otra.Prueba , eventos.tercera.prueba",
        "renaser.campanas.raices-landings=eventos.tercera.prueba=https://tercera.prueba"})
class RutaUrlIT extends PruebaDeCampanas {

    private static final String SUBDOMINIO = "http://eventos.prueba";
    private static final String LANDING = "<!doctype html><html lang=\"es\"><head><title>Riqueza con Propósito</title>"
            + "<link rel=\"stylesheet\" href=\"/l/COD/v1/_astro/estilo.css\"></head><body><h1>Riqueza con Propósito</h1>"
            + "<p>Miércoles 16 de septiembre, 7:00 p. m.</p><a href=\"/l/COD/v1/registro/\">Quiero asistir</a></body></html>";
    private static final String REGISTRO = "<!doctype html><html lang=\"es\"><body><form>"
            + "<label for=\"n\">Nombre completo</label><input id=\"n\" name=\"nombre\" type=\"text\">"
            + "<label for=\"t\">WhatsApp</label><input id=\"t\" name=\"telefono\" type=\"tel\">"
            + "<button type=\"submit\">Enviar</button></form></body></html>";

    @Test
    void unaLandingConRutaSeAbreEnElSubdominioConLaVersionAprobada() throws Exception {
        crearSemana("semana-ruta");
        UUID campana = crearCampana(semana.getId(), "Riqueza", dia(16).getId());
        UUID variante = crearVariante(campana, "Generador");
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();

        JsonNode detalle = json(ruta(variante, "Sistema de Alto Rendimiento").andExpect(status().isOk()));
        assertThat(detalle.get("rutaUrl").asString()).isEqualTo("sistema-de-alto-rendimiento");
        assertThat(detalle.get("enlacePropio").asString()).isEqualTo("https://eventos.prueba/sistema-de-alto-rendimiento");
        assertThat(detalle.get("dominioLandings").asString()).isEqualTo("eventos.prueba");
        assertThat(detalle.get("dominiosLandings").toString())
                .isEqualTo("[\"eventos.prueba\",\"otra.prueba\",\"eventos.tercera.prueba\"]");
        assertThat(detalle.get("enlace").asString()).isEqualTo("/l/" + codigo + "/");
        // La campaña también la trae: la «Lista para publicar» copia este link.
        JsonNode resumen = leer("/api/admin/campanas/" + campana).get("variantes").get(0);
        assertThat(resumen.get("enlacePropio").asString()).isEqualTo("https://eventos.prueba/sistema-de-alto-rendimiento");

        // Sin versión aprobada, la ruta no lleva a ningún lado.
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/")).andExpect(status().isNotFound());

        subirSitioZip(variante, 1, zip(Map.of(
                "index.html", LANDING.replace("COD", codigo),
                "registro/index.html", REGISTRO,
                "_astro/estilo.css", "body{color:red}"))).andExpect(status().isCreated());
        postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isOk());

        // El link del anuncio, sin barra final: la agrega y conserva la query (UTM, fbclid).
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento").queryParam("utm_source", "facebook"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/sistema-de-alto-rendimiento/?utm_source=facebook"));
        // Se sirve ahí mismo, sin redirigir a /l/<código>/v1/: la dirección que se ve es la bonita.
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("Riqueza con Propósito")))
                .andExpect(header().string("Cache-Control", "public, max-age=60"))
                .andExpect(header().doesNotExist("X-Robots-Tag"));
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/registro"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/sistema-de-alto-rendimiento/registro/"));
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/registro/"))
                .andExpect(content().string(containsString("WhatsApp")));
        // Un archivo pedido por ruta relativa puede cambiar al aprobar otra versión: no se guarda un año.
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/_astro/estilo.css"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(header().string("Cache-Control", not(containsString("immutable"))));
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/no-existe.css")).andExpect(status().isNotFound());
        mvc.perform(get(SUBDOMINIO + "/l/ruta/otra-ruta/")).andExpect(status().isNotFound());

        // En el dominio del CRM la misma ruta vive bajo /l/ruta/, y el link de siempre sigue valiendo.
        mvc.perform(get("/l/ruta/sistema-de-alto-rendimiento"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/l/ruta/sistema-de-alto-rendimiento/"));
        mvc.perform(get("/l/" + codigo + "/")).andExpect(status().isFound())
                .andExpect(header().string("Location", "/l/" + codigo + "/v1/"));

        // Archivada, la ruta deja de servirse y queda libre.
        postJson("/api/admin/variantes/" + variante + "/archivar", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.rutaUrl").doesNotExist());
        mvc.perform(get(SUBDOMINIO + "/l/ruta/sistema-de-alto-rendimiento/")).andExpect(status().isNotFound());
    }

    @Test
    void laRutaSeNormalizaNoSeRepiteYSeSueltaAlArchivar() throws Exception {
        crearSemana("semana-ruta-unica");
        UUID campana = crearCampana(semana.getId(), "Riqueza", dia(16).getId());
        UUID a = crearVariante(campana, "Landing A");
        UUID b = crearVariante(campana, "Landing B");

        ruta(a, "  Ñandú Fest 2026!! ").andExpect(status().isOk()).andExpect(jsonPath("$.rutaUrl").value("nandu-fest-2026"));
        // Guardar la misma no cambia nada.
        ruta(a, "nandu-fest-2026").andExpect(status().isOk()).andExpect(jsonPath("$.rutaUrl").value("nandu-fest-2026"));

        ruta(b, "NANDU fest 2026").andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("ruta_ocupada"));
        ruta(b, "l").andExpect(status().isUnprocessableContent());
        ruta(b, "api").andExpect(status().isUnprocessableContent());
        ruta(b, "-?-").andExpect(status().isUnprocessableContent());
        ruta(b, "x".repeat(81)).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/admin/variantes/" + b)).andExpect(jsonPath("$.rutaUrl").doesNotExist());

        postJson("/api/admin/variantes/" + a + "/archivar", "").andExpect(status().isOk());
        ruta(b, "nandu-fest-2026").andExpect(status().isOk()).andExpect(jsonPath("$.rutaUrl").value("nandu-fest-2026"));
        // Vacía la quita: queda solo /l/<código>/.
        ruta(b, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.rutaUrl").doesNotExist())
                .andExpect(jsonPath("$.enlacePropio").doesNotExist());
        // Una archivada no se cambia.
        ruta(a, "otra").andExpect(status().isConflict());
    }

    @Test
    void laRaizDelSubdominioLlevaAlSitioPrincipal() throws Exception {
        mvc.perform(get(SUBDOMINIO + "/l/ruta/"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://www.prueba"));
    }

    @Test
    void elSubdominioPuedeRegistrarYLaConsolaSigueGuardando() throws Exception {
        // La lista de CORS del perfil de pruebas está vacía: entran el subdominio y el propio CRM (api-base).
        mvc.perform(options("/api/intake")
                        .header("Origin", "https://eventos.prueba")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://eventos.prueba"));
        mvc.perform(options("/api/admin/eventos")
                        .header("Origin", "https://crm.prueba")
                        .header("Access-Control-Request-Method", "PUT"))
                .andExpect(status().isOk());
        mvc.perform(options("/api/intake")
                        .header("Origin", "https://sitio-de-otro.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cadaLandingSeAbreSoloEnElDominioQueEligio() throws Exception {
        crearSemana("semana-dominios");
        UUID campana = crearCampana(semana.getId(), "Riqueza", dia(16).getId());
        UUID a = crearVariante(campana, "En el principal");
        UUID b = crearVariante(campana, "En otro dominio");
        String codigoB = leer("/api/admin/variantes/" + b).get("codigo").asString();

        ruta(a, "gran-evento").andExpect(status().isOk())
                .andExpect(jsonPath("$.dominioLandings").value("eventos.prueba"))
                .andExpect(jsonPath("$.enlacePropio").value("https://eventos.prueba/gran-evento"));
        // La misma ruta en otro dominio sí se puede; en el mismo, no.
        ruta(b, "gran-evento").andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("ruta_ocupada"));
        ruta(b, "gran-evento", "https://OTRA.prueba/").andExpect(status().isOk())
                .andExpect(jsonPath("$.dominioLandings").value("otra.prueba"))
                .andExpect(jsonPath("$.enlacePropio").value("https://otra.prueba/gran-evento"));
        // Un dominio que no está conectado no se acepta.
        ruta(b, "gran-evento", "sitio-de-otro.com").andExpect(status().isUnprocessableContent());
        // Cambiar solo la ruta conserva el dominio elegido.
        ruta(b, "gran-evento-2").andExpect(status().isOk())
                .andExpect(jsonPath("$.enlacePropio").value("https://otra.prueba/gran-evento-2"));
        ruta(b, "gran-evento").andExpect(status().isOk());

        subirSitioZip(b, 1, zip(Map.of("index.html", LANDING.replace("COD", codigoB), "registro/index.html", REGISTRO)))
                .andExpect(status().isCreated());
        postJson("/api/admin/variantes/" + b + "/aprobar", "{\"confirmoRevisionManual\":true}").andExpect(status().isOk());

        // En su dominio se abre B; en el principal la misma ruta es de A, que no tiene versión aprobada.
        mvc.perform(get("http://otra.prueba/l/ruta/gran-evento/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Riqueza con Propósito")));
        mvc.perform(get(SUBDOMINIO + "/l/ruta/gran-evento/")).andExpect(status().isNotFound());
        mvc.perform(get("http://eventos.tercera.prueba/l/ruta/gran-evento/")).andExpect(status().isNotFound());
    }

    @Test
    void cadaDominioTieneSuRaizYPuedeRegistrar() throws Exception {
        mvc.perform(get("http://eventos.tercera.prueba/l/ruta/"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://tercera.prueba"));
        mvc.perform(get("http://otra.prueba/l/ruta/")).andExpect(status().isNotFound());
        mvc.perform(options("/api/intake")
                        .header("Origin", "https://otra.prueba")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://otra.prueba"));
    }

    private ResultActions ruta(UUID variante, String ruta, String dominio) throws Exception {
        return putJson("/api/admin/variantes/" + variante + "/ruta-url",
                "{\"rutaUrl\":" + JSON.writeValueAsString(ruta) + ",\"dominio\":" + JSON.writeValueAsString(dominio) + "}");
    }

    private ResultActions ruta(UUID variante, String ruta) throws Exception {
        return putJson("/api/admin/variantes/" + variante + "/ruta-url",
                "{\"rutaUrl\":" + JSON.writeValueAsString(ruta) + "}");
    }
}
