package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.campanas.aplicacion.SembradorDePlaybooks;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Spec 039, C4: playbooks de fábrica (sembrado, catálogo, alta desde un modelo, y que no se mezclan con lo real). */
class PlaybooksIT extends PruebaDeAltas {

    @Autowired SembradorDePlaybooks sembrador;

    UUID gratuito;
    UUID pagado;

    @BeforeEach
    void sembrar() {
        sembrador.sembrar();
        gratuito = modelo("EVENTO_GRATUITO");
        pagado = modelo("EVENTO_PAGADO");
    }

    /** {@code PruebaDeIntegracion} borra {@code campana} y no conoce las tablas de la conversación del bot. */
    @org.junit.jupiter.api.AfterEach
    void limpiarRecorridos() {
        com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos.todo(jdbc);
    }

    UUID modelo(String tipo) {
        return jdbc.sql("select id from crm.campana where playbook = ?").param(tipo).query(UUID.class).single();
    }

    JsonNode recorrido(Object campana) throws Exception {
        return leer("/api/admin/campanas/" + campana + "/recorrido/flujo");
    }

    String desdeModelo(UUID modelo, String nombre, String extraCampana) {
        return """
                {"evento":{"nombre":"%s","quienDirige":"Ana Torres"},"copiarDe":"%s","prepararConIA":false,
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","cupos":80%s}}"""
                .formatted(nombre, modelo, enDias(30), extraCampana);
    }

    @Test
    @DisplayName("el sembrado crea dos modelos con su borrador, es idempotente y no deja rastro en eventos ni marcas")
    void sembrado() throws Exception {
        sembrador.sembrar(); // un segundo arranque
        assertThat(jdbc.sql("select count(*) from crm.campana where playbook is not null").query(Long.class).single())
                .isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.evento where slug = 'playbooks-de-fabrica' and archivado_en is not null")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.recorrido_flujo f join crm.campana c on c.id = f.campana_id"
                + " where c.playbook is not null").query(Long.class).single()).isEqualTo(2);
        assertThat(recorrido(gratuito).path("tipo").asString()).isEqualTo("GRATUITO");
        assertThat(recorrido(pagado).path("tipo").asString()).isEqualTo("PAGADO");
        assertThat(recorrido(gratuito).path("versionVigente").isNumber()).isFalse();
        // No sale en la lista de archivados ni en la de activos.
        assertThat(json(mvcGet("/api/admin/eventos?archivados=true")).toString()).doesNotContain("Playbooks de fábrica");
        assertThat(json(mvcGet("/api/admin/eventos")).toString()).doesNotContain("Playbooks de fábrica");
    }

    org.springframework.test.web.servlet.ResultActions mvcGet(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /playbooks: ocho tipos, dos disponibles con sus variables; el de pago pide precio y cobro")
    void catalogo() throws Exception {
        JsonNode lista = leer("/api/admin/playbooks");

        assertThat(lista).hasSize(8);
        long disponibles = 0;
        for (JsonNode p : lista) {
            if (p.get("disponible").asBoolean()) {
                disponibles++;
                assertThat(p.get("modeloId").asString()).isNotBlank();
            } else {
                assertThat(p.get("variables")).isEmpty();
            }
        }
        assertThat(disponibles).isEqualTo(2);
        JsonNode pago = null;
        for (JsonNode p : lista) {
            if (p.get("tipo").asString().equals("EVENTO_PAGADO")) pago = p;
        }
        assertThat(pago.get("nombre").asString()).isEqualTo("Evento pagado");
        assertThat(pago.get("variables").toString()).contains("\"clave\":\"fecha\"", "\"clave\":\"precio\"", "\"clave\":\"cobro\"", "\"nombre\":\"Precio\"");
    }

    @Test
    @DisplayName("alta desde el modelo gratuito: nace con el borrador del modelo, sin versión publicada ni ruta activa")
    void altaDesdeElGratuito() throws Exception {
        JsonNode creada = json(alta(UUID.randomUUID(), desdeModelo(gratuito, "Evento desde modelo", ""))
                .andExpect(status().isCreated()));

        JsonNode suyo = recorrido(creada.get("campanaId").asString());
        assertThat(suyo.get("tipo").asString()).isEqualTo("GRATUITO");
        assertThat(suyo.get("borrador")).isEqualTo(recorrido(gratuito).get("borrador"));
        assertThat(suyo.get("borradorRevision").asLong()).isEqualTo(1);
        assertThat(suyo.path("versionVigente").isNumber()).isFalse();
        JsonNode campana = leer("/api/admin/campanas/" + creada.get("campanaId").asString());
        assertThat(campana.get("rutaActiva").asBoolean()).isFalse();
        assertThat(campana.get("acceso").asString()).isEqualTo("GRATIS");
        assertThat(jdbc.sql("select count(*) from crm.envio_programado").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("alta desde el modelo de pago: nace de pago con el borrador PAGADO y pide precio y cobro")
    void altaDesdeElPagado() throws Exception {
        JsonNode sinPrecio = json(alta(UUID.randomUUID(), desdeModelo(pagado, "Pago sin precio", ""))
                .andExpect(status().isUnprocessableContent()));
        assertThat(sinPrecio.get("campos").propertyNames()).contains("campana.precio");

        JsonNode creada = json(alta(UUID.randomUUID(), desdeModelo(pagado, "Pago desde modelo",
                ",\"precio\":150,\"enlacePago\":\"https://pay.ejemplo.test/x\"")).andExpect(status().isCreated()));

        assertThat(recorrido(creada.get("campanaId").asString()).get("tipo").asString()).isEqualTo("PAGADO");
        assertThat(leer("/api/admin/campanas/" + creada.get("campanaId").asString()).get("acceso").asString())
                .isEqualTo("PAGO");
    }

    @Test
    @DisplayName("un reintento con la misma clave no duplica el borrador")
    void idempotente() throws Exception {
        UUID clave = UUID.randomUUID();
        String cuerpo = desdeModelo(gratuito, "Reintento", "");
        alta(clave, cuerpo).andExpect(status().isCreated());
        alta(clave, cuerpo).andExpect(status().isOk());

        assertThat(jdbc.sql("select count(*) from crm.recorrido_flujo").query(Long.class).single()).isEqualTo(3);
    }

    @Test
    @DisplayName("un tipo sin contenido: 409 playbook_sin_contenido y no se crea nada")
    void sinContenido() throws Exception {
        UUID sinRecorrido = UUID.fromString(altaSimple("Falso modelo", enDias(40), "", false).get("campanaId").asString());
        jdbc.sql("update crm.campana set playbook = 'MASTERCLASS_VIRTUAL' where id = ?").param(sinRecorrido).update();
        long eventos = jdbc.sql("select count(*) from crm.evento").query(Long.class).single();
        long campanas = jdbc.sql("select count(*) from crm.campana").query(Long.class).single();

        JsonNode r = json(alta(UUID.randomUUID(), desdeModelo(sinRecorrido, "No debe nacer", ""))
                .andExpect(status().isConflict()));

        assertThat(r.get("codigo").asString()).isEqualTo("playbook_sin_contenido");
        assertThat(jdbc.sql("select count(*) from crm.evento").query(Long.class).single()).isEqualTo(eventos);
        assertThat(jdbc.sql("select count(*) from crm.campana").query(Long.class).single()).isEqualTo(campanas);
    }

    @Test
    @DisplayName("publicar el modelo es 409 campana_de_fabrica, en la campaña y en su conversación")
    void elModeloNoSePublica() throws Exception {
        JsonNode r = json(publicar(gratuito, UUID.randomUUID(), true).andExpect(status().isConflict()));
        assertThat(r.get("codigo").asString()).isEqualTo("campana_de_fabrica");

        JsonNode c = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/admin/campanas/" + gratuito + "/recorrido/publicaciones")
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}")).andExpect(status().isConflict()));
        assertThat(c.get("code").asString()).isEqualTo("campana_de_fabrica");
    }

    @Test
    @DisplayName("un segundo modelo del mismo tipo lo rechaza la base")
    void unModeloPorTipo() {
        UUID otra = UUID.fromString(altaSimple2());
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbc.sql("update crm.campana set playbook = 'EVENTO_GRATUITO' where id = ?").param(otra).update())
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    String altaSimple2() {
        try {
            return altaSimple("Otra", enDias(50), "", false).get("campanaId").asString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("editar el modelo cambia las campañas nuevas y no las ya creadas")
    void editarElModelo() throws Exception {
        JsonNode antes = json(alta(UUID.randomUUID(), desdeModelo(gratuito, "Antes del cambio", ""))
                .andExpect(status().isCreated()));
        JsonNode vista = recorrido(gratuito);
        ObjectNode editado = (ObjectNode) vista.get("borrador").deepCopy();
        ((ObjectNode) editado.get("pasos").get(0).get("mensaje")).put("texto", "Texto del modelo ya revisado {{evento}}");
        mvc.perform(put("/api/admin/campanas/" + gratuito + "/recorrido/borrador")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"definicion\":" + editado + ",\"borradorRevision\":" + vista.get("borradorRevision").asLong() + "}"))
                .andExpect(status().isOk());

        JsonNode despues = json(alta(UUID.randomUUID(), desdeModelo(gratuito, "Despues del cambio", ""))
                .andExpect(status().isCreated()));

        String yaCreada = recorrido(antes.get("campanaId").asString()).get("borrador").get("pasos").get(0).get("mensaje")
                .get("texto").asString();
        String nueva = recorrido(despues.get("campanaId").asString()).get("borrador").get("pasos").get(0).get("mensaje")
                .get("texto").asString();
        assertThat(nueva).isEqualTo("Texto del modelo ya revisado {{evento}}");
        assertThat(yaCreada).isNotEqualTo(nueva);
    }

    @Test
    @DisplayName("el modelo no cuenta en la frase de entrada de otras campañas")
    void noChocaConLasFrases() throws Exception {
        JsonNode creada = altaSimple("Campaña real", enDias(35), "", false);
        JsonNode avisos = leer("/api/admin/campanas/" + creada.get("campanaId").asString());
        assertThat(avisos.get("avisos").toString()).doesNotContain("Evento gratuito").doesNotContain("Evento pagado");
    }
}
