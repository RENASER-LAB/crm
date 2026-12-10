package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot;
import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot.Consentimiento;
import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot.Plantilla;
import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot.Solicitud;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot.Resultado;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** El cliente de {@code POST /v1/difusion} (spec 046, C-05) contra un bot en loopback: el cuerpo, la clave y lo que contesta. */
class DifusionConversacionTest {

    final ObjectMapper json = new ObjectMapper();
    final UUID principal = UUID.randomUUID();
    final UUID envio = UUID.randomUUID();
    BotFalsoHttp bot;
    DifusionConversacion.Http cliente;

    @BeforeEach
    void preparar() {
        bot = new BotFalsoHttp(principal, UUID.randomUUID());
        cliente = new DifusionConversacion.Http(new ConversationClient(bot.url(), "token", Duration.ofSeconds(3), true, json,
                Clock.systemUTC()), json, () -> principal);
    }

    Solicitud solicitud(UUID cuenta) {
        var permiso = new Consentimiento("IMPORTADO_ACEPTO", "texto aceptado", "difusion-importada-v1", "2026-12-10T15:00:00Z",
                Map.of("archivo", "lista.xlsx", "fila", "7"));
        return new Solicitud(cuenta, "51987654321", "Ana", envio,
                new Plantilla("taller_abierto", "es", Map.of("1", "Ana", "2", "el taller")), permiso, "MARKETING");
    }

    @Test
    @DisplayName("manda el cuerpo del contrato con la Idempotency-Key = id del envío, y la cuenta principal si no se dice otra")
    void mandaElContrato() throws Exception {
        bot.responder("POST /v1/difusion", 200, "{\"resultado\":\"PLANTILLA\",\"envio_id\":\"wamid.1\"}");

        var r = cliente.pedir(solicitud(null));

        assertThat(r.resultado()).isEqualTo(Resultado.PLANTILLA);
        assertThat(r.envioId()).isEqualTo("wamid.1");
        var p = bot.recibidas.getFirst();
        assertThat(p.cabeceras()).containsEntry("idempotency-key", envio.toString());
        JsonNode c = json.readTree(p.cuerpo());
        assertThat(c.path("account_id").asString()).isEqualTo(principal.toString());
        assertThat(c.path("interlocutor").asString()).isEqualTo("51987654321");
        assertThat(c.path("nombre").asString()).isEqualTo("Ana");
        assertThat(c.path("difusion_envio_id").asString()).isEqualTo(envio.toString());
        assertThat(c.path("plantilla").path("name").asString()).isEqualTo("taller_abierto");
        assertThat(c.path("plantilla").path("language").asString()).isEqualTo("es");
        assertThat(c.path("plantilla").path("variables").path("2").asString()).isEqualTo("el taller");
        assertThat(c.path("categoria").asString()).isEqualTo("MARKETING");
        var consentimiento = c.path("consentimiento");
        assertThat(consentimiento.path("origen").asString()).isEqualTo("IMPORTADO_ACEPTO");
        assertThat(consentimiento.path("texto").asString()).isEqualTo("texto aceptado");
        assertThat(consentimiento.path("version").asString()).isEqualTo("difusion-importada-v1");
        assertThat(consentimiento.path("aceptado_en").asString()).isEqualTo("2026-12-10T15:00:00Z");
        assertThat(consentimiento.path("evidencia").path("archivo").asString()).isEqualTo("lista.xlsx");
        assertThat(consentimiento.path("evidencia").path("fila").asString()).isEqualTo("7");
    }

    @Test
    @DisplayName("a una persona sin nombre en la lista no le manda «nombre»: el respaldo ya va en la variable (A-09)")
    void sinNombreNoMandaElCampo() throws Exception {
        bot.responder("POST /v1/difusion", 200, "{\"resultado\":\"PLANTILLA\"}");
        var permiso = new Consentimiento("IMPORTADO_ACEPTO", "texto aceptado", "difusion-importada-v1", "2026-12-10T15:00:00Z",
                Map.of("archivo", "lista.xlsx", "fila", "8"));
        for (String vacio : new String[] {"", "   ", null}) {
            cliente.pedir(new Solicitud(null, "51987654322", vacio, UUID.randomUUID(),
                    new Plantilla("taller_abierto", "es", Map.of("1", "de nuevo", "2", "el taller")), permiso, null));
        }

        assertThat(bot.recibidas).hasSize(3).allSatisfy(p -> assertThat(json.readTree(p.cuerpo()).has("nombre")).isFalse());
    }

    @Test
    @DisplayName("sin categoría conocida no manda «categoria»: el bot la deja en blanco")
    void sinCategoriaNoMandaElCampo() throws Exception {
        bot.responder("POST /v1/difusion", 200, "{\"resultado\":\"PLANTILLA\"}");
        cliente.pedir(new Solicitud(null, "51987654322", "Ana", UUID.randomUUID(),
                new Plantilla("taller_abierto", "es", Map.of("1", "Ana")),
                new Consentimiento("IMPORTADO_ACEPTO", "t", "v", "2026-12-10T15:00:00Z", Map.of("archivo", "l.xlsx")), null));

        assertThat(json.readTree(bot.recibidas.getFirst().cuerpo()).has("categoria")).isFalse();
    }

    @Test
    @DisplayName("con la cuenta de otro número manda esa cuenta")
    void mandaLaCuentaPedida() throws Exception {
        UUID otra = UUID.randomUUID();
        bot.responder("POST /v1/difusion", 200, "{\"resultado\":\"PLANTILLA\"}");

        cliente.pedir(solicitud(otra));

        assertThat(json.readTree(bot.recibidas.getFirst().cuerpo()).path("account_id").asString()).isEqualTo(otra.toString());
    }

    @Test
    @DisplayName("un rechazo por calendario trae retry_after y es reprogramable")
    void calendarioSeReprograma() {
        bot.responder("POST /v1/difusion", 200,
                "{\"resultado\":\"RECHAZADO\",\"motivo\":\"calendario_tope_diario\",\"retry_after\":\"2026-12-11T14:00:00Z\"}");

        var r = cliente.pedir(solicitud(null));

        assertThat(r.esReprogramable()).isTrue();
        assertThat(r.retryAfter()).isEqualTo(Instant.parse("2026-12-11T14:00:00Z"));
    }

    @Test
    @DisplayName("sin_permiso y SUPRIMIDO son definitivos; un 409 es un conflicto de idempotencia")
    void definitivos() {
        bot.responder("POST /v1/difusion", 200, "{\"resultado\":\"RECHAZADO\",\"motivo\":\"sin_permiso\"}");
        var sinPermiso = cliente.pedir(solicitud(null));
        assertThat(sinPermiso.esReprogramable()).isFalse();
        assertThat(sinPermiso.motivo()).isEqualTo("sin_permiso");

        bot.responder("POST /v1/difusion", 409, "{\"code\":\"idempotencia_conflicto\"}");
        assertThat(cliente.pedir(solicitud(null)).motivo()).isEqualTo("idempotencia_conflicto");
    }

    @Test
    @DisplayName("429 y 5xx significan «el bot no está disponible»: se reintenta con la misma clave")
    void noDisponible() {
        bot.responder("POST /v1/difusion", 503, "{}");

        assertThatThrownBy(() -> cliente.pedir(solicitud(null))).isInstanceOf(DifusionAlBot.NoDisponible.class);
    }
}
