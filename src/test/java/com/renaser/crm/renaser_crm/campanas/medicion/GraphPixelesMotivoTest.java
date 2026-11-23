package com.renaser.crm.renaser_crm.campanas.medicion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cómo se traduce cada error de la Graph API al motivo que ve el equipo en la consola. */
class GraphPixelesMotivoTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode error(String json) {
        return JSON.readTree(json);
    }

    @Test
    void missingPermsSinSubcodigoEsFaltaDeAccesoNoUnaCaida() {
        // Respuesta real de Meta (23 nov 2026) para un Pixel de otro portafolio.
        JsonNode cuerpo = error("""
                {"error":{"message":"(#100) Missing perms","type":"OAuthException","code":100}}""");
        assertThat(GraphPixeles.motivo(400, cuerpo)).isEqualTo(FalloMeta.Motivo.SIN_ACCESO);
    }

    @Test
    void cien_conSubcodigo33SigueSiendoSinAcceso() {
        JsonNode cuerpo = error("""
                {"error":{"message":"Unsupported get request","code":100,"error_subcode":33}}""");
        assertThat(GraphPixeles.motivo(400, cuerpo)).isEqualTo(FalloMeta.Motivo.SIN_ACCESO);
    }

    @Test
    void otroCien_noDePermisosSigueSiendoNoResponde() {
        JsonNode cuerpo = error("""
                {"error":{"message":"(#100) Invalid parameter","code":100}}""");
        assertThat(GraphPixeles.motivo(400, cuerpo)).isEqualTo(FalloMeta.Motivo.NO_RESPONDE);
    }

    @Test
    void tokenVencidoEsSinToken() {
        JsonNode cuerpo = error("""
                {"error":{"message":"Error validating access token","code":190}}""");
        assertThat(GraphPixeles.motivo(400, cuerpo)).isEqualTo(FalloMeta.Motivo.SIN_TOKEN);
    }

    @Test
    void limiteOCaidaEsNoResponde() {
        assertThat(GraphPixeles.motivo(503, null)).isEqualTo(FalloMeta.Motivo.NO_RESPONDE);
        JsonNode limite = error("""
                {"error":{"message":"User request limit reached","code":17}}""");
        assertThat(GraphPixeles.motivo(400, limite)).isEqualTo(FalloMeta.Motivo.NO_RESPONDE);
    }
}
