package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.whatsapp.plantillas.PlantillasMeta;

import tools.jackson.databind.json.JsonMapper;

/**
 * El adaptador real de plantillas contra un servidor simulado: la forma de lo que se manda a Graph API
 * y la traducción de sus respuestas. Ninguna petición sale a la red.
 */
class GraphPlantillasMetaTest {

    private static final String URL = "https://graph.prueba/v23.0/WABA123/message_templates";

    private MockRestServiceServer servidor;
    private GraphPlantillasMeta meta;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        MetaProperties propiedades = new MetaProperties(null, "secreto", "token", "PHONE", "WABA123", null,
                "v23.0", "https://graph.prueba", 1000, 1000, 1024, "es", 1, 60000);
        meta = new GraphPlantillasMeta(builder.build(), propiedades, JsonMapper.builder().build());
    }

    @Test
    @DisplayName("crear manda nombre, idioma, categoría, cuerpo con ejemplos y botones de respuesta rápida")
    void crear() {
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"name":"aviso_taller","language":"es","category":"UTILITY",
                         "components":[
                           {"type":"BODY","text":"Hola {{1}}, gracias.","example":{"body_text":[["María"]]}},
                           {"type":"BUTTONS","buttons":[{"type":"QUICK_REPLY","text":"Confirmo"}]}]}
                        """, org.springframework.test.json.JsonCompareMode.STRICT))
                .andRespond(withSuccess("{\"id\":\"987\",\"status\":\"PENDING\",\"category\":\"UTILITY\"}",
                        MediaType.APPLICATION_JSON));

        PlantillasMeta.Creada creada = meta.crear(new PlantillasMeta.Solicitud("aviso_taller", "es", "UTILITY",
                "Hola {{1}}, gracias.", List.of("María"), List.of("Confirmo")));

        assertThat(creada.metaId()).isEqualTo("987");
        assertThat(creada.estado()).isEqualTo("PENDING");
        servidor.verify();
    }

    @Test
    @DisplayName("un 400 de Meta al crear se explica con su error_user_msg")
    void rechazoDeMeta() {
        servidor.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"error":{"message":"Invalid parameter","code":100,
                          "error_user_title":"Nombre en uso","error_user_msg":"Ya existe una plantilla con ese nombre"}}
                        """));

        assertThatThrownBy(() -> meta.crear(new PlantillasMeta.Solicitud("aviso", "es", "UTILITY", "Hola.",
                List.of(), List.of())))
                .isInstanceOf(PlantillasMeta.PlantillaRechazadaPorMetaException.class)
                .hasMessageContaining("Ya existe una plantilla con ese nombre");
    }

    @Test
    @DisplayName("un token sin whatsapp_business_management es un problema de credencial, no de la plantilla")
    void sinPermiso() {
        servidor.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"(#200) Permissions error\",\"code\":200}}"));

        assertThatThrownBy(() -> meta.crear(new PlantillasMeta.Solicitud("aviso", "es", "UTILITY", "Hola.",
                List.of(), List.of())))
                .isInstanceOf(PlantillasMeta.MetaNoDisponibleException.class)
                .hasMessageContaining("whatsapp_business_management");
    }

    @Test
    @DisplayName("listar recorre las páginas y saca cuerpo, botones, cabecera y motivo")
    void listar() {
        servidor.expect(requestTo(URL + "?fields=id,name,language,status,category,rejected_reason,components&limit=100"))
                .andRespond(withSuccess("""
                        {"data":[{"id":"1","name":"entrada_evento","language":"es","status":"APPROVED",
                                  "category":"UTILITY","components":[
                                    {"type":"HEADER","format":"IMAGE"},
                                    {"type":"BODY","text":"Hola {{1}}, tu entrada para {{2}}. Gracias."}]}],
                         "paging":{"next":"https://graph.prueba/v23.0/WABA123/message_templates?after=X"}}
                        """, MediaType.APPLICATION_JSON));
        servidor.expect(requestTo("https://graph.prueba/v23.0/WABA123/message_templates?after=X"))
                .andRespond(withSuccess("""
                        {"data":[{"id":"2","name":"promo","language":"es","status":"REJECTED",
                                  "rejected_reason":"INCORRECT_CATEGORY","category":"MARKETING","components":[
                                    {"type":"BODY","text":"Oferta."},
                                    {"type":"BUTTONS","buttons":[{"type":"QUICK_REPLY","text":"Quiero"}]}]}]}
                        """, MediaType.APPLICATION_JSON));

        List<PlantillasMeta.Remota> todas = meta.listar();

        assertThat(todas).hasSize(2);
        assertThat(todas.get(0).cabecera()).isEqualTo("IMAGE");
        assertThat(todas.get(0).cuerpo()).contains("{{2}}");
        assertThat(todas.get(1).motivo()).isEqualTo("INCORRECT_CATEGORY");
        assertThat(todas.get(1).botones()).containsExactly("Quiero");
        servidor.verify();
    }
}
