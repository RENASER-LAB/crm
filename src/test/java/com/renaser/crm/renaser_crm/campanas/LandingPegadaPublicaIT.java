package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * Una landing pegada o subida como un solo archivo (por ejemplo, el código copiado de Systeme.io) también se abre en
 * su «Ruta URL» del subdominio y en {@code /l/<código>/}: el CRM sirve la misma página final que se copia, completa,
 * con la medición y el registro.
 */
@TestPropertySource(properties = {
        "renaser.campanas.dominio-landings=https://Eventos.Prueba/",
        "renaser.campanas.raiz-landings=https://www.prueba"})
class LandingPegadaPublicaIT extends PruebaDeCampanas {

    private static final String SUBDOMINIO = "http://eventos.prueba";
    private static final String V16 = "Riqueza — Miércoles 16";

    @Test
    void unaLandingPegadaSeSirveEnSuRutaYEnSuEnlace() throws Exception {
        crearSemana("semana-pegada");
        UUID campana = crearCampana(semana.getId(), "Riqueza", dia(16).getId());
        UUID variante = crearVariante(campana, "Pegada de Systeme");
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        putJson("/api/admin/variantes/" + variante + "/ruta-url", "{\"rutaUrl\":\"riqueza-pegada\"}")
                .andExpect(status().isOk());

        subir(variante, "landing.html", landing("Riqueza con Propósito", V16)).andExpect(status().isCreated());

        // Sin aprobar: la ruta y el enlace del anuncio no llevan a ningún lado...
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/")).andExpect(status().isNotFound());
        mvc.perform(get("/l/" + codigo + "/")).andExpect(status().isNotFound());
        // ...y la versión por su número se ve para revisarla, pero sin registrar, sin medir y fuera de los buscadores.
        mvc.perform(get("/l/" + codigo + "/v1/"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex"))
                .andExpect(content().string(containsString("rn_vista=1")));

        aprobar(variante);
        String descargada = mvc.perform(get("/api/admin/variantes/" + variante + "/html-final"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // En el subdominio, sin barra final: la agrega y conserva la query (UTM, fbclid).
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada").queryParam("utm_source", "facebook"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/riqueza-pegada/?utm_source=facebook"));
        // La página final completa, la misma que se descarga: documento entero, con la medición y el registro.
        String servida = mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(header().string("Cache-Control", "public, max-age=60"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().doesNotExist("X-Robots-Tag"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(servida).isEqualTo(descargada)
                .startsWith("<!doctype html>")
                .contains("Riqueza con Propósito", "/l/" + codigo + "/medicion.js?v=1", "RenaserRegistro.iniciarRegistro")
                .doesNotContain("rn_vista");
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/index.html")).andExpect(status().isOk());
        // No tiene otros archivos.
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/estilo.css")).andExpect(status().isNotFound());
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/gracias/")).andExpect(status().isNotFound());

        // El enlace de siempre lleva a la aprobada, que se sirve igual.
        mvc.perform(get("/l/" + codigo + "/").queryParam("utm_source", "facebook"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/l/" + codigo + "/v1/?utm_source=facebook"));
        mvc.perform(get("/l/" + codigo + "/v1"))
                .andExpect(status().isMovedPermanently())
                .andExpect(header().string("Location", "/l/" + codigo + "/v1/"));
        mvc.perform(get("/l/" + codigo + "/v1/"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "public, max-age=300"))
                .andExpect(header().doesNotExist("X-Robots-Tag"))
                .andExpect(content().string(not(containsString("rn_vista"))));
        mvc.perform(get("/l/" + codigo + "/v1/registro.js")).andExpect(status().isNotFound());
        mvc.perform(get("/l/" + codigo + "/v9/")).andExpect(status().isNotFound());

        // Aprobar otra versión cambia lo que muestra la misma ruta en la siguiente visita.
        subir(variante, "landing-v2.html", landing("Riqueza versión dos", V16)).andExpect(status().isCreated());
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/"))
                .andExpect(content().string(containsString("Riqueza con Propósito")));
        aprobar(variante);
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Riqueza versión dos")))
                .andExpect(content().string(containsString("/l/" + codigo + "/medicion.js?v=2")));
        // La anterior sigue en su número, ya no aprobada.
        mvc.perform(get("/l/" + codigo + "/v1/")).andExpect(header().string("X-Robots-Tag", "noindex"));

        // Archivada, deja de servirse.
        postJson("/api/admin/variantes/" + variante + "/archivar", "").andExpect(status().isOk());
        mvc.perform(get(SUBDOMINIO + "/l/ruta/riqueza-pegada/")).andExpect(status().isNotFound());
        mvc.perform(get("/l/" + codigo + "/v2/")).andExpect(status().isNotFound());
    }

    private void aprobar(UUID variante) throws Exception {
        putJson("/api/admin/variantes/" + variante + "/mapeo", "{\"opciones\":[{\"etiqueta\":\"" + V16
                + "\",\"diaEventoId\":\"" + dia(16).getId() + "\"}]}").andExpect(status().isOk());
        postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isOk());
    }
}
