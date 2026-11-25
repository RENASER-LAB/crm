package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.conversationclient.BotFalsoHttp;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** Spec 039, C-09: el CRM como puente hacia los flujos del bot (simular, ejecuciones, ejecutar y personas). */
class FlujosProxyIT extends PruebaDeAltas {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000039a1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000039a2");
    static final String TOKEN = "credencial-ficticia-flujos-it";
    static final BotFalsoHttp BOT = new BotFalsoHttp(CUENTA, CONSOLA);
    static final UUID CAMPANA = UUID.fromString("0199aabc-0000-7000-8000-0000000039c1");
    static final UUID RECORRIDO = UUID.fromString("0199aabc-0000-7000-8000-0000000039e1");
    static final String BASE = "/api/admin/campanas/" + CAMPANA + "/recorrido";

    @DynamicPropertySource
    static void bot(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", BOT::url);
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
    }

    @BeforeEach
    void limpiarBot() {
        BOT.limpiar();
    }

    @Test
    @DisplayName("simular no manda cuerpo, devuelve los pasos en camelCase con las dos ramas y no expone la credencial")
    void simular() throws Exception {
        BOT.responder("POST /v1/recorridos/{id}/flujos/{id}/simular", 200, """
                {"flujo":"gracias","nombre":"Gracias","activo":false,"pasos":[
                 {"paso":0,"tipo":"CONDICION","rama":null,"en_minutos":15,"descripcion":"¿Respondió?","resumen":null,"estado":"SALDRIA","motivo":null},
                 {"paso":1,"tipo":"ENVIAR_TEXTO","rama":"si","en_minutos":15,"descripcion":"Texto","resumen":"Gracias","estado":"SALDRIA","motivo":null},
                 {"paso":2,"tipo":"ENVIAR_TEXTO","rama":"no","en_minutos":15,"descripcion":"Texto","resumen":"Gracias","estado":"OMITIDO","motivo":"ventana_cerrada"}],
                 "token_interno":"no-debe-salir"}""");

        var r = mvc.perform(post(BASE + "/flujos/gracias/simulacion")).andExpect(status().isOk()).andReturn().getResponse();
        JsonNode cuerpo = JSON.readTree(r.getContentAsString());

        assertThat(cuerpo.get("pasos")).hasSize(3);
        assertThat(cuerpo.get("pasos").get(1).get("rama").asString()).isEqualTo("si");
        assertThat(cuerpo.get("pasos").get(2).get("enMinutos").asInt()).isEqualTo(15);
        assertThat(cuerpo.get("pasos").get(2).get("motivo").asString()).isEqualTo("ventana_cerrada");
        assertThat(r.getContentAsString()).doesNotContain(TOKEN, "no-debe-salir", "Bearer");
        var enviada = BOT.de("POST", "/v1/recorridos/" + CAMPANA + "/flujos/gracias/simular").getFirst();
        assertThat(enviada.cuerpo()).isNullOrEmpty();
        assertThat(enviada.cabeceras().toString().toLowerCase()).contains("bearer " + TOKEN.toLowerCase());
    }

    @Test
    @DisplayName("ejecuciones: la persona llega enmascarada y la página se pasa al bot")
    void ejecuciones() throws Exception {
        BOT.responder("GET /v1/recorridos/{id}/flujos/{id}/ejecuciones", 200, """
                {"items":[{"recorrido_id":"%s","persona":"+51 ••• ••• 123","paso":1,"descripcion":"Texto","estado":"ENVIADO",
                 "motivo":null,"hora":"2026-11-24T10:00:00Z","prueba":false}],"siguiente":2}""".formatted(RECORRIDO));

        JsonNode r = json(mvc.perform(get(BASE + "/flujos/gracias/ejecuciones?pagina=1")).andExpect(status().isOk()));

        assertThat(r.get("items").get(0).get("persona").asString()).isEqualTo("+51 ••• ••• 123");
        assertThat(r.get("items").get(0).get("recorridoId").asString()).isEqualTo(RECORRIDO.toString());
        assertThat(r.get("siguiente").asInt()).isEqualTo(2);
        assertThat(BOT.de("GET", "/v1/recorridos/" + CAMPANA + "/flujos/gracias/ejecuciones").getFirst().query())
                .containsEntry("pagina", "1");
    }

    @Test
    @DisplayName("ejecutar manda la Idempotency-Key al bot, audita sin teléfono y el flujo apagado es 409 flujo_apagado")
    void ejecutar() throws Exception {
        BOT.responder("POST /v1/recorridos/{id}/flujos/{id}/ejecutar", 202, "{\"filas\":2}");
        UUID clave = UUID.randomUUID();
        var peticion = post(BASE + "/flujos/gracias/ejecuciones").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"recorridoId\":\"" + RECORRIDO + "\"}");

        JsonNode r = json(mvc.perform(peticion).andExpect(status().isAccepted()));

        assertThat(r.get("filas").asInt()).isEqualTo(2);
        var enviada = BOT.de("POST", "/v1/recorridos/" + CAMPANA + "/flujos/gracias/ejecutar").getFirst();
        assertThat(enviada.cabeceras().toString().toLowerCase()).contains(clave.toString());
        assertThat(enviada.cuerpo()).contains(RECORRIDO.toString());
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLUJO_EJECUTADO' and entidad_id = ?")
                .param(CAMPANA).query(String.class).single()).contains("gracias", RECORRIDO.toString()).doesNotContain("+51");

        BOT.responder("POST /v1/recorridos/{id}/flujos/{id}/ejecutar", 409,
                "{\"code\":\"flujo_apagado\",\"detail\":\"El flujo está apagado\"}");
        JsonNode apagado = json(mvc.perform(post(BASE + "/flujos/gracias/ejecuciones")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"recorridoId\":\"" + RECORRIDO + "\"}")).andExpect(status().isConflict()));
        assertThat(apagado.get("code").asString()).isEqualTo("flujo_apagado");
    }

    @Test
    @DisplayName("personas del recorrido: lista con el teléfono enmascarado; sin persona, 422; un id de flujo raro no sale")
    void personas() throws Exception {
        BOT.responder("GET /v1/recorridos/{id}/personas", 200, "{\"items\":[{\"recorrido_id\":\"" + RECORRIDO
                + "\",\"nombre\":\"Ana\",\"telefono_enmascarado\":\"+51 ••• ••• 123\"}]}");

        JsonNode r = json(mvc.perform(get(BASE + "/personas")).andExpect(status().isOk()));
        assertThat(r.get(0).get("recorridoId").asString()).isEqualTo(RECORRIDO.toString());
        assertThat(r.get(0).get("telefono").asString()).isEqualTo("+51 ••• ••• 123");

        mvc.perform(post(BASE + "/flujos/gracias/ejecuciones").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnprocessableContent());
        mvc.perform(post(BASE + "/flujos/..%2Fotro/simulacion")).andExpect(status().is4xxClientError());
        assertThat(BOT.recibidas.stream().anyMatch(p -> p.ruta().contains("otro"))).isFalse();
    }

    @Test
    @DisplayName("si el bot no contesta: 503 bot_no_disponible; si rechaza la credencial: 502, nunca 401")
    void botCaido() throws Exception {
        BOT.responder("POST /v1/recorridos/{id}/flujos/{id}/simular", 500, "{}");
        assertThat(json(mvc.perform(post(BASE + "/flujos/gracias/simulacion")).andExpect(status().isServiceUnavailable()))
                .get("code").asString()).isEqualTo("bot_no_disponible");

        BOT.responder("POST /v1/recorridos/{id}/flujos/{id}/simular", 401, "{\"code\":\"token_invalido\"}");
        assertThat(json(mvc.perform(post(BASE + "/flujos/gracias/simulacion")).andExpect(status().isBadGateway()))
                .get("code").asString()).isEqualTo("bandeja_credencial");
    }
}
