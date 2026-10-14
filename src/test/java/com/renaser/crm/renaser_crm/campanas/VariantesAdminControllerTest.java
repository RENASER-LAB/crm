package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** US1 contra la API: organizar, subir, historial, rechazos y duplicar. */
class VariantesAdminControllerTest extends PruebaDeCampanas {

    @Autowired VarianteRepository variantes;

    @Test
    @DisplayName("una campaña atada a un dia de otro evento da 422; nombre repetido en el evento da 409")
    void diaAjeno() throws Exception {
        Evento week = crearSemana("renaser-week");
        Evento otro = crearEvento("otro", 0, 3);
        UUID diaAjeno = crearDiaFuturo(otro).getId();

        postJson("/api/admin/eventos/" + week.getId() + "/campanas",
                "{\"nombre\":\"Riqueza\",\"diaEventoId\":\"" + diaAjeno + "\"}")
                .andExpect(status().is(422));

        crearCampana(week.getId(), "Riqueza · Mié 16", dia(16).getId());
        postJson("/api/admin/eventos/" + week.getId() + "/campanas", "{\"nombre\":\"riqueza · mié 16\"}")
                .andExpect(status().isConflict());

        mvc.perform(get("/api/admin/eventos/" + week.getId() + "/campanas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].diaEventoId").value(dia(16).getId().toString()))
                .andExpect(jsonPath("$[0].codigo").isString())
                .andExpect(jsonPath("$[0].rutaActiva").value(false))
                .andExpect(jsonPath("$[0].variantes.length()").value(0));
    }

    @Test
    @DisplayName("subir v1, volver a subir el mismo archivo (sin cambios), subir v2 y ver el historial")
    void subirYVersionar() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID campana = crearCampana(week.getId(), "Riqueza · Mié 16", dia(16).getId());
        UUID variante = crearVariante(campana, "Hero negro");
        String v8 = Fixtures.landing("v8-hero.html");

        JsonNode v1 = json(subir(variante, "RENASER_WEEK_V8_Hero_Final (1).html", v8).andExpect(status().isCreated()));
        assertThat(v1.get("versionVigente").asInt()).isEqualTo(1);
        assertThat(v1.get("sinCambios").asBoolean()).isFalse();
        assertThat(v1.get("opciones")).hasSize(4);

        subir(variante, "otra-vez.html", v8)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sinCambios").value(true))
                .andExpect(jsonPath("$.versionVigente").value(1));

        subir(variante, "v2.html", v8.replace("</body>", "<!-- v2 --></body>")).andExpect(status().isCreated());

        JsonNode detalle = leer("/api/admin/variantes/" + variante);
        assertThat(detalle.get("versionVigente").asInt()).isEqualTo(2);
        assertThat(detalle.get("versiones")).hasSize(2);
        assertThat(detalle.get("versiones").get(0).get("numero").asInt()).isEqualTo(2);
        assertThat(detalle.get("versiones").get(1).get("bytes").asInt())
                .isEqualTo(v8.getBytes(StandardCharsets.UTF_8).length);
        assertThat(detalle.get("revision").get("version").asInt()).isEqualTo(2);
        assertThat(detalle.get("endpointRegistro").asString()).isEqualTo("https://crm.prueba/api/intake");
        // Solo las fechas de su campaña (specs/011, FR-012): la campaña es del 16.
        assertThat(detalle.get("diasEvento")).hasSize(1);
    }

    @Test
    @DisplayName("mas de 5 MB da 413 y algo que no es HTML da 415; la variante no cambia")
    void rechazos() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID variante = crearVariante(crearCampana(week.getId(), "C", null), "A");

        byte[] grande = new byte[5 * 1024 * 1024 + 1];
        Arrays.fill(grande, (byte) 'a');
        byte[] prefijo = "<html><body>".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(prefijo, 0, grande, 0, prefijo.length);
        subir(variante, "grande.html", grande).andExpect(status().is(413));
        subir(variante, "notas.txt", "<html><body>hola</body></html>").andExpect(status().isUnsupportedMediaType());
        subir(variante, "falso.html", "%PDF-1.7 no soy html").andExpect(status().isUnsupportedMediaType());

        assertThat(variantes.findById(variante).orElseThrow().getVersionVigente()).isNull();
        assertThat(leer("/api/admin/variantes/" + variante).get("etiqueta").asString()).isEqualTo("Sin página");
    }

    @Test
    @DisplayName("duplicar a una campaña de otro evento: v1 con el mismo HTML, sin mapeo, revisada desde cero")
    void duplicar() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID origen = crearVariante(crearCampana(week.getId(), "Riqueza", dia(16).getId()), "Verde");
        String verde = Fixtures.landing("verde-v2.html");
        subir(origen, "verde.html", verde).andExpect(status().isCreated());
        subir(origen, "verde-2.html", verde.replace("</body>", "<!-- 2 --></body>")).andExpect(status().isCreated());

        Evento otro = crearEvento("otro-evento", 0, 3);
        UUID destino = crearCampana(otro.getId(), "Poder", null);

        JsonNode copia = json(postJson("/api/admin/variantes/" + origen + "/duplicar",
                "{\"campanaId\":\"" + destino + "\",\"nombre\":\"Verde (copia)\"}").andExpect(status().isCreated()));

        assertThat(copia.get("campanaId").asString()).isEqualTo(destino.toString());
        assertThat(copia.get("versionVigente").asInt()).isEqualTo(1);
        assertThat(copia.get("versiones").get(0).get("sha256").asString())
                .isEqualTo(leer("/api/admin/variantes/" + origen).get("versiones").get(0).get("sha256").asString());
        assertThat(copia.get("mapeo").findValues("confirmado")).noneMatch(JsonNode::asBoolean);
        assertThat(copia.get("revision")).isNotNull();
        assertThat(variantes.findById(UUID.fromString(copia.get("id").asString())).orElseThrow().getDuplicadaDe())
                .isEqualTo(origen);
    }

    @Test
    @DisplayName("la vista previa sale como texto plano adjunto, montada en modo vista-previa")
    void vistaPrevia() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID variante = crearVariante(crearCampana(week.getId(), "C", null), "A");
        subir(variante, "a.html", Fixtures.landing("v8-hero.html")).andExpect(status().isCreated());

        String cuerpo = mvc.perform(get("/api/admin/variantes/" + variante + "/versiones/1/vista-previa"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/plain;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(cuerpo).contains("\"modo\":\"vista-previa\"").contains("RenaserRegistro.iniciarRegistro(");
        mvc.perform(get("/api/admin/variantes/" + variante + "/versiones/9/vista-previa"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("archivar la campaña archiva sus variantes y ya no admite subidas")
    void archivar() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID campana = crearCampana(week.getId(), "C", null);
        UUID variante = crearVariante(campana, "A");

        mvc.perform(post("/api/admin/campanas/" + campana + "/archivar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ARCHIVADA"))
                .andExpect(jsonPath("$.variantes[0].estado").value("ARCHIVADA"))
                .andExpect(jsonPath("$.variantes[0].etiqueta").value("Archivada"));

        subir(variante, "a.html", landing("Hola")).andExpect(status().isConflict());
    }
}
