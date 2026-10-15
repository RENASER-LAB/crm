package com.renaser.crm.renaser_crm.recorridos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaFalsa;
import com.renaser.crm.renaser_crm.conversationclient.BandejaPropiedades;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** T033: el bot falso de {@code dev} imita el calendario de contacto para recorrer la consola sin levantar el bot. */
class BandejaFalsaCalendarioTest {
    final JsonMapper json = JsonMapper.builder().build();
    final BandejaFalsa falsa = new BandejaFalsa(new BandejaPropiedades(false, null, null, null, 3000), json,
            Clock.fixed(Instant.parse("2026-10-15T15:00:00Z"), ZoneOffset.UTC));

    @Test
    @DisplayName("trae los valores de fábrica y un cambio con la revisión vista sube la revisión; con otra, 409")
    void leerYCambiar() {
        JsonNode c = falsa.calendario(falsa.cuenta()).cuerpo();
        assertThat(c.path("hora_inicio").asString()).isEqualTo("08:00");
        assertThat(c.path("hora_fin").asString()).isEqualTo("20:00");
        assertThat(c.path("tope_comercial_dia").asInt()).isEqualTo(1);
        assertThat(c.path("tope_comercial_semana").asInt()).isEqualTo(3);
        assertThat(c.path("tope_transaccional_dia").asInt()).isEqualTo(3);
        assertThat(c.path("zona").asString()).isEqualTo("America/Lima");

        JsonNode cambio = json.readTree("{\"expected_revision\":1,\"hora_fin\":\"21:00\",\"tope_comercial_dia\":2}");
        BandejaConversacion.Respuesta ok = falsa.cambiarCalendario(falsa.cuenta(), cambio, "k1");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.cuerpo().path("revision").asInt()).isEqualTo(2);
        assertThat(ok.cuerpo().path("hora_fin").asString()).isEqualTo("21:00");
        // Mismo reintento: la misma respuesta.
        assertThat(falsa.cambiarCalendario(falsa.cuenta(), cambio, "k1").cuerpo().path("revision").asInt()).isEqualTo(2);
        // Con la revisión vieja: 409 revision_obsoleta.
        BandejaConversacion.Respuesta viejo = falsa.cambiarCalendario(falsa.cuenta(), cambio, "k2");
        assertThat(viejo.status()).isEqualTo(409);
        assertThat(viejo.codigo()).isEqualTo("revision_obsoleta");
    }

    @Test
    @DisplayName("rechaza topes negativos, horas mal escritas y un horario al revés")
    void valida() {
        for (String malo : new String[] {"{\"expected_revision\":1,\"tope_comercial_dia\":-1}",
                "{\"expected_revision\":1,\"hora_inicio\":\"8am\"}", "{\"expected_revision\":1,\"hora_inicio\":\"21:00\"}"}) {
            BandejaConversacion.Respuesta r = falsa.cambiarCalendario(falsa.cuenta(), json.readTree(malo), "k-" + malo.hashCode());
            assertThat(r.status()).isEqualTo(422);
            assertThat(r.codigo()).isEqualTo("calendario_invalido");
        }
        assertThat(falsa.calendario(falsa.cuenta()).cuerpo().path("revision").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("otra cuenta es credencial rechazada; las decisiones de una conversación traen el motivo")
    void cuentaYDecisiones() {
        assertThatThrownBy(() -> falsa.calendario(UUID.randomUUID())).isInstanceOf(BandejaConversacion.CredencialRechazada.class);
        UUID conversacion = UUID.fromString(falsa.conversaciones(falsa.cuenta(), Map.of()).cuerpo().path("items").get(0)
                .path("conversation_id").asString());
        JsonNode d = falsa.decisionesCalendario(falsa.cuenta(), conversacion, null).cuerpo();
        assertThat(d.path("items")).hasSize(2);
        assertThat(d.path("items").get(0).path("motivo").asString()).startsWith("calendario_");
        assertThat(falsa.decisionesCalendario(falsa.cuenta(), UUID.randomUUID(), null).status()).isEqualTo(404);
    }
}
