package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * «¿Qué hace esta cuenta?» (specs/016): el propósito se guarda y se valida en llano, queda auditado, viaja en el
 * catálogo con la herencia resuelta y el simulador dice qué ofrecería cada cuenta. Falla seguro: una cuenta nueva es
 * {@code NINGUNO} y una campaña archivada se publica como no válida.
 */
class RedesPropositoIT extends PruebaRedes {

    private ResultActions poner(String cuenta, String cuerpo) throws Exception {
        return mvc.perform(put(BASE + "/cuentas/" + cuenta + "/proposito").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private JsonNode cuentaDelCatalogo(long desde, String id) throws Exception {
        for (JsonNode c : leer(catalogo(desde)).path("cuentas")) {
            if (c.path("source_id").asString().endsWith(id)) return c;
        }
        return null;
    }

    private UUID campanaDe(String slug) {
        return campana(crearEvento(slug, 30, 5));
    }

    private String regla(String cuenta, String campanaId, String modo) {
        return "{\"cuentaId\":" + (cuenta == null ? "null" : "\"" + cuenta + "\"") + ",\"alcance\":\"TODAS\","
                + "\"disparador\":\"CUALQUIER_DM\",\"palabras\":[],\"acciones\":[{\"tipo\":\"ENVIAR_DM\",\"texto\":\"Hola\"}],"
                + "\"campanaId\":" + (campanaId == null ? "null" : "\"" + campanaId + "\"")
                + (modo == null ? "" : ",\"campanaModo\":\"" + modo + "\"") + "}";
    }

    private JsonNode crearRegla(String cuerpo) throws Exception {
        return leer(mvc.perform(post(BASE + "/reglas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isCreated()));
    }

    @Test
    @DisplayName("una cuenta nueva es NINGUNO: la vista y el catálogo lo dicen, sin campaña")
    void porDefectoNinguno() throws Exception {
        JsonNode c = conectarInstagram();
        assertThat(c.path("proposito").path("tipo").asString()).isEqualTo("NINGUNO");
        assertThat(c.path("proposito").path("valido").asBoolean()).isTrue();
        JsonNode p = cuentaDelCatalogo(0, IG).path("proposito");
        assertThat(p.path("tipo").asString()).isEqualTo("NINGUNO");
        assertThat(p.path("campana").isNull()).isTrue();
    }

    @Test
    @DisplayName("EVENTO exige una campaña activa; guardar sube la revisión, queda auditado y viaja con el código")
    void eventoConCampana() throws Exception {
        String cuenta = conectarInstagram().path("id").asString();
        JsonNode sinCampana = leer(poner(cuenta, "{\"tipo\":\"EVENTO\"}").andExpect(status().isUnprocessableContent()));
        assertThat(sinCampana.path("campos").path("campanaId").asString()).contains("Elige la campaña");
        assertThat(leer(poner(cuenta, "{\"tipo\":\"EVENTO\",\"campanaId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isUnprocessableContent())).path("campos").has("campanaId")).isTrue();
        assertThat(leer(poner(cuenta, "{\"tipo\":\"RARO\"}").andExpect(status().isUnprocessableContent())).path("campos").has("tipo")).isTrue();

        UUID camp = campanaDe("evento-prop-1");
        long antes = leer(catalogo(0)).path("revision").asLong();
        JsonNode v = leer(poner(cuenta, "{\"tipo\":\"EVENTO\",\"campanaId\":\"" + camp + "\"}").andExpect(status().isOk()));
        assertThat(v.path("proposito").path("tipo").asString()).isEqualTo("EVENTO");
        assertThat(v.path("proposito").path("campanaNombre").asString()).isEqualTo("Campaña de redes");
        assertThat(v.path("revision").asLong()).isGreaterThan(antes);

        JsonNode p = cuentaDelCatalogo(0, IG).path("proposito");
        assertThat(p.path("tipo").asString()).isEqualTo("EVENTO");
        assertThat(p.path("valido").asBoolean()).isTrue();
        assertThat(p.path("campana").path("id").asString()).isEqualTo(camp.toString());
        assertThat(p.path("campana").path("codigo").asString()).startsWith("r");

        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'RED_CUENTA_PROPOSITO'").query(String.class).single();
        assertThat(detalle).contains("NINGUNO").contains("EVENTO");
    }

    @Test
    @DisplayName("archivar la campaña de la cuenta la publica como no válida y cambia el ETag, aunque ninguna revisión suba")
    void campanaArchivada() throws Exception {
        String cuenta = conectarInstagram().path("id").asString();
        UUID camp = campanaDe("evento-prop-2");
        poner(cuenta, "{\"tipo\":\"EVENTO\",\"campanaId\":\"" + camp + "\"}").andExpect(status().isOk());
        long revision = leer(catalogo(0)).path("revision").asLong();
        String etag = catalogo(revision).andReturn().getResponse().getHeader("ETag");

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(camp).update();

        String nuevo = catalogo(revision).andReturn().getResponse().getHeader("ETag");
        assertThat(nuevo).isNotEqualTo(etag);
        JsonNode p = cuentaDelCatalogo(revision, IG).path("proposito");
        assertThat(p.path("valido").asBoolean()).isFalse();
        assertThat(p.path("motivo").asString()).contains("archivada");
        assertThat(p.path("campana").isNull()).isTrue();
        assertThat(leer(mvc.perform(get(BASE + "/cuentas")).andExpect(status().isOk())).get(0).path("proposito").path("valido").asBoolean()).isFalse();
        // Y no se puede elegir una archivada.
        assertThat(leer(poner(cuenta, "{\"tipo\":\"EVENTO\",\"campanaId\":\"" + camp + "\"}").andExpect(status().isUnprocessableContent()))
                .path("campos").path("campanaId").asString()).contains("archivada");
    }

    @Test
    @DisplayName("cada tipo guarda solo lo suyo; SOLO_ENLACE lleva su texto y GENERICO pide la guía")
    void tipos() throws Exception {
        String cuenta = conectarInstagram().path("id").asString();
        JsonNode solo = leer(poner(cuenta, "{\"tipo\":\"SOLO_ENLACE\",\"texto\":\"Escríbenos por WhatsApp\",\"boton\":\"Ir a WhatsApp\",\"guia\":\"nada\"}")
                .andExpect(status().isOk())).path("proposito");
        assertThat(solo.path("texto").asString()).isEqualTo("Escríbenos por WhatsApp");
        assertThat(solo.path("boton").asString()).isEqualTo("Ir a WhatsApp");
        assertThat(solo.path("guia").asString("")).isEmpty();
        assertThat(leer(poner(cuenta, "{\"tipo\":\"SOLO_ENLACE\",\"boton\":\"Un botón demasiado largo para caber\"}")
                .andExpect(status().isUnprocessableContent())).path("campos").has("boton")).isTrue();

        assertThat(leer(poner(cuenta, "{\"tipo\":\"GENERICO\"}").andExpect(status().isUnprocessableContent())).path("campos").has("guia")).isTrue();
        JsonNode g = leer(poner(cuenta, "{\"tipo\":\"GENERICO\",\"guia\":\"Asesoría para empresas.\","
                + "\"preguntas\":[{\"pregunta\":\"¿Atienden pymes?\",\"respuesta\":\"Sí.\"},{\"pregunta\":\"\",\"respuesta\":\"\"}]}")
                .andExpect(status().isOk())).path("proposito");
        assertThat(g.path("texto").asString("")).isEmpty();
        assertThat(g.path("preguntas")).hasSize(1);
        JsonNode enCatalogo = cuentaDelCatalogo(0, IG).path("proposito");
        assertThat(enCatalogo.path("guia").asString()).isEqualTo("Asesoría para empresas.");
        assertThat(enCatalogo.path("preguntas").get(0).path("pregunta").asString()).isEqualTo("¿Atienden pymes?");
        assertThat(leer(poner(cuenta, "{\"tipo\":\"GENERICO\",\"guia\":\"x\",\"preguntas\":[{\"pregunta\":\"¿Y?\"}]}")
                .andExpect(status().isUnprocessableContent())).path("campos").has("preguntas")).isTrue();

        assertThat(leer(poner(cuenta, "{\"tipo\":\"GENERICO\",\"guia\":\"" + "x".repeat(1001) + "\"}")
                .andExpect(status().isUnprocessableContent())).path("campos").path("guia").asString()).contains("hasta 1000");
        StringBuilder veintiuna = new StringBuilder();
        for (int i = 0; i < 21; i++) veintiuna.append(i == 0 ? "" : ",").append("{\"pregunta\":\"P").append(i).append("\",\"respuesta\":\"R\"}");
        assertThat(leer(poner(cuenta, "{\"tipo\":\"GENERICO\",\"guia\":\"x\",\"preguntas\":[" + veintiuna + "]}")
                .andExpect(status().isUnprocessableContent())).path("campos").path("preguntas").asString()).contains("Hasta 20");

        JsonNode h = leer(poner(cuenta, "{\"tipo\":\"HUMANO\"}").andExpect(status().isOk())).path("proposito");
        assertThat(h.path("tipo").asString()).isEqualTo("HUMANO");
        assertThat(h.path("guia").asString("")).isEmpty();
        poner(UUID.randomUUID().toString(), "{\"tipo\":\"HUMANO\"}").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("la campaña de la regla: «la de la cuenta» viaja sin campaña; una explícita, con su código; archivada, como ninguna")
    void modosDeCampanaEnLaRegla() throws Exception {
        UUID camp = campanaDe("evento-prop-3");

        JsonNode cuenta = crearRegla(regla(null, camp.toString(), "CUENTA"));
        assertThat(cuenta.path("campanaModo").asString()).isEqualTo("CUENTA");
        assertThat(cuenta.path("campanaId").asString("")).isEmpty(); // la campaña explícita se descarta: es «la de la cuenta»

        JsonNode explicita = crearRegla(regla(null, camp.toString(), null));
        assertThat(explicita.path("campanaModo").asString()).isEqualTo("EXPLICITA"); // cliente anterior: con campaña
        JsonNode ninguna = crearRegla(regla(null, null, null));
        assertThat(ninguna.path("campanaModo").asString()).isEqualTo("NINGUNA"); // cliente anterior: sin campaña

        assertThat(leer(mvc.perform(post(BASE + "/reglas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(regla(null, null, "EXPLICITA"))).andExpect(status().isUnprocessableContent()))
                .path("campos").has("campanaId")).isTrue();
        assertThat(leer(mvc.perform(post(BASE + "/reglas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(regla(null, null, "OTRA"))).andExpect(status().isUnprocessableContent()))
                .path("campos").has("campanaModo")).isTrue();

        for (String id : new String[] {cuenta.path("id").asString(), explicita.path("id").asString(), ninguna.path("id").asString()}) {
            mvc.perform(post(BASE + "/reglas/" + id + "/activar")).andExpect(status().isOk());
        }
        JsonNode reglas = leer(catalogo(0)).path("reglas");
        for (JsonNode r : reglas) {
            String modo = r.path("campana_modo").asString();
            if ("EXPLICITA".equals(modo)) assertThat(r.path("campana").path("codigo").asString()).startsWith("r");
            else assertThat(r.path("campana").isNull()).as(modo).isTrue();
        }

        // Archivar la campaña: la regla explícita deja de ofrecerla, aunque su revisión no cambie.
        long revision = leer(catalogo(0)).path("revision").asLong();
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(camp).update();
        boolean vista = false;
        for (JsonNode r : leer(catalogo(revision)).path("reglas")) {
            if (r.path("source_id").asString().equals("regla:" + explicita.path("id").asString())) {
                vista = true;
                assertThat(r.path("campana").isNull()).isTrue();
                assertThat(r.path("campana_modo").asString()).isEqualTo("EXPLICITA");
            }
        }
        assertThat(vista).as("la regla con campaña propia viaja de nuevo").isTrue();
    }

    @Test
    @DisplayName("el simulador dice qué ofrecería cada cuenta y de dónde sale, con avisos en llano; y qué pasa con un mensaje sin regla")
    void simuladorPorCuenta() throws Exception {
        String ig = conectarInstagram().path("id").asString();
        String fb = conectar("FACEBOOK", PAGINA_1, TOKEN).path("id").asString();
        conectar("FACEBOOK", PAGINA_2, TOKEN);
        UUID a = campanaDe("evento-prop-4a");
        UUID b = campanaDe("evento-prop-4b");
        poner(ig, "{\"tipo\":\"EVENTO\",\"campanaId\":\"" + a + "\"}").andExpect(status().isOk());
        poner(fb, "{\"tipo\":\"EVENTO\",\"campanaId\":\"" + b + "\"}").andExpect(status().isOk());

        // «La de cada cuenta»: cada una ofrece lo suyo; la tercera no tiene campaña y se avisa.
        JsonNode r = leer(mvc.perform(post(BASE + "/reglas/simular").contentType(MediaType.APPLICATION_JSON).content(
                "{\"regla\":{\"disparador\":\"CUALQUIER_DM\",\"alcance\":\"TODAS\",\"palabras\":[],\"acciones\":[{\"tipo\":\"ENVIAR_DM\",\"texto\":\"Hola\"}],"
                        + "\"campanaModo\":\"CUENTA\"},\"evento\":{\"tipo\":\"DM\",\"texto\":\"hola\"}}")).andExpect(status().isOk()));
        assertThat(r.path("porCuenta")).hasSize(3);
        JsonNode deIg = filaDe(r.path("porCuenta"), "renaser_ig");
        assertThat(deIg.path("ofrece").path("origen").asString()).isEqualTo("CUENTA");
        assertThat(deIg.path("ofrece").path("codigo").asString()).isEqualTo(codigoDe(a));
        assertThat(deIg.path("aviso").isNull()).isTrue();
        long sinCampana = 0;
        for (JsonNode f : r.path("porCuenta")) {
            if (f.path("ofrece").isNull()) {
                sinCampana++;
                assertThat(f.path("aviso").asString()).contains("no hay campaña");
            }
        }
        assertThat(sinCampana).isEqualTo(1);
        assertThat(r.path("mensajeDirecto")).hasSize(3);
        assertThat(filaDe(r.path("mensajeDirecto"), "renaser_ig").path("queHace").asString()).contains("Habla solo de");

        // Una campaña explícita en una regla para todas: se respeta, con aviso en las cuentas de otra campaña.
        JsonNode e = leer(mvc.perform(post(BASE + "/reglas/simular").contentType(MediaType.APPLICATION_JSON).content(
                "{\"regla\":{\"disparador\":\"CUALQUIER_DM\",\"alcance\":\"TODAS\",\"palabras\":[],\"acciones\":[{\"tipo\":\"ENVIAR_DM\",\"texto\":\"Hola\"}],"
                        + "\"campanaModo\":\"EXPLICITA\",\"campanaId\":\"" + a + "\"},\"evento\":{\"tipo\":\"DM\",\"texto\":\"hola\"}}"))
                .andExpect(status().isOk()));
        assertThat(filaDe(e.path("porCuenta"), "renaser_ig").path("ofrece").path("origen").asString()).isEqualTo("REGLA");
        assertThat(filaDe(e.path("porCuenta"), "renaser_ig").path("aviso").isNull()).isTrue();
        String aviso = "";
        for (JsonNode f : e.path("porCuenta")) {
            if (f.path("cuentaId").asString().equals(fb)) aviso = f.path("aviso").asString();
        }
        assertThat(aviso).contains("pero esta regla ofrecerá");
    }

    private String codigoDe(UUID campana) {
        return jdbc.sql("select codigo from crm.campana where id = ?").param(campana).query(String.class).single();
    }

    private static JsonNode filaDe(JsonNode lista, String usuario) {
        for (JsonNode f : lista) if (usuario.equals(f.path("usuario").asString())) return f;
        throw new AssertionError("No hay fila de " + usuario);
    }
}
