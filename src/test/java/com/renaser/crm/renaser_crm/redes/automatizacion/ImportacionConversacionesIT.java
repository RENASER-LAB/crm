package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.FalsoConexionMeta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.PorteroFalso;

import tools.jackson.databind.JsonNode;

/**
 * «Traer conversaciones recientes» (specs/014): el CRM solo le avisa al portero, que lee de Meta y deja la historia en
 * la Bandeja. Aquí el portero es el falso: se prueba lo que le toca al CRM, que es pedirlo (también con la cuenta
 * apagada), no tocar Meta, traducir los fallos a un aviso llano, auditar solo conteos y no filtrar ningún token.
 */
class ImportacionConversacionesIT extends PruebaRedes {

    @Autowired
    PorteroFalso portero;

    @Autowired
    FalsoConexionMeta meta;

    @AfterEach
    void restablecerPortero() {
        portero.caido(false);
        portero.importacion(null);
        portero.importaciones().clear();
        portero.historial(null);
    }

    private JsonNode importar(String id) throws Exception {
        return leer(mvc.perform(post(BASE + "/cuentas/" + id + "/importar-conversaciones")).andExpect(status().isOk()));
    }

    @Test
    @DisplayName("con la cuenta apagada (recién conectada) pide al portero importar, y devuelve los conteos")
    void funcionaConLaCuentaApagada() throws Exception {
        JsonNode c = conectarInstagram();
        assertThat(c.path("activa").asBoolean()).isFalse();

        JsonNode r = importar(c.path("id").asString());

        assertThat(r.path("estado").asString()).isEqualTo("OK");
        assertThat(r.path("conversaciones").asInt()).isEqualTo(2);
        assertThat(r.path("mensajesNuevos").asInt()).isEqualTo(5);
        assertThat(portero.importaciones()).containsExactly("cuenta:instagram:" + IG);
        // Solo lee: la cuenta sigue apagada y el catálogo del portero no cambió.
        assertThat(leer(mvc.perform(get(BASE + "/cuentas")).andExpect(status().isOk())).get(0).path("estado").asString())
                .isEqualTo("PAUSADA");
    }

    @Test
    @DisplayName("Facebook también: viaja como cuenta:facebook:<Página> y el portero la reconoce como messenger")
    void facebook() throws Exception {
        JsonNode c = conectar("FACEBOOK", PAGINA_2, TOKEN);
        importar(c.path("id").asString());
        assertThat(portero.importaciones()).containsExactly("cuenta:facebook:" + PAGINA_2);
    }

    @Test
    @DisplayName("el aviso del portero (permiso faltante, acceso a mensajes apagado…) llega tal cual a la consola")
    void avisoDeMeta() throws Exception {
        String id = conectarInstagram().path("id").asString();
        var n = json.createObjectNode();
        n.put("estado", "ERROR").put("aviso", "Activa «Permitir acceso a los mensajes» en Instagram.");
        portero.importacion(n);

        JsonNode r = importar(id);

        assertThat(r.path("estado").asString()).isEqualTo("ERROR");
        assertThat(r.path("aviso").asString()).contains("Permitir acceso a los mensajes");
        assertThat(r.path("conversaciones").asInt()).isZero();
    }

    @Test
    @DisplayName("repetir enseguida: el portero responde ESPERA y la consola lo dice")
    void espera() throws Exception {
        String id = conectarInstagram().path("id").asString();
        var n = json.createObjectNode();
        n.put("estado", "ESPERA").put("aviso", "Ya se trajeron las conversaciones hace un momento. Espera unos minutos.");
        portero.importacion(n);

        JsonNode r = importar(id);

        assertThat(r.path("estado").asString()).isEqualTo("ESPERA");
        assertThat(r.path("aviso").asString()).contains("Espera");
    }

    @Test
    @DisplayName("sin portero: aviso llano, nunca un error 5xx ni detalles internos")
    void porteroCaido() throws Exception {
        String id = conectarInstagram().path("id").asString();
        portero.caido(true);

        JsonNode r = importar(id);

        assertThat(r.path("estado").asString()).isEqualTo("ERROR");
        assertThat(r.path("aviso").asString()).contains("no responde").doesNotContain("Exception");
    }

    @Test
    @DisplayName("una cuenta que pide reconexión no llama al portero y dice que hay que reconectarla")
    void requiereReconexion() throws Exception {
        String id = conectarInstagram().path("id").asString();
        jdbc.sql("update crm.red_cuenta set estado = 'REQUIERE_RECONEXION'").update();

        JsonNode r = importar(id);

        assertThat(r.path("estado").asString()).isEqualTo("ERROR");
        assertThat(r.path("aviso").asString()).contains("reconectarse");
        assertThat(portero.importaciones()).isEmpty();
    }

    @Test
    @DisplayName("una cuenta que no existe, 404; y desconectada también")
    void noExiste() throws Exception {
        mvc.perform(post(BASE + "/cuentas/" + UUID.randomUUID() + "/importar-conversaciones")).andExpect(status().isNotFound());
        String id = conectarInstagram().path("id").asString();
        mvc.perform(post(BASE + "/cuentas/" + id + "/desconectar")).andExpect(status().isNoContent());
        mvc.perform(post(BASE + "/cuentas/" + id + "/importar-conversaciones")).andExpect(status().isNotFound());
        assertThat(portero.importaciones()).isEmpty();
    }

    @Test
    @DisplayName("queda en la auditoría solo con conteos: nunca un token ni un mensaje")
    void auditoria() throws Exception {
        String id = conectarInstagram().path("id").asString();
        importar(id);

        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'RED_CUENTA_HISTORIAL'")
                .query(String.class).single();
        assertThat(detalle).contains("\"mensajesNuevos\":5").doesNotContain(TOKEN).doesNotContain("pagina-1-xxxxxxxxxxxxxxxx");
    }

    @Test
    @DisplayName("la respuesta y la salud no llevan ningún token")
    void sinTokens() throws Exception {
        String id = conectarInstagram().path("id").asString();
        String cuerpo = importar(id).toString();
        String salud = leer(mvc.perform(get(BASE + "/cuentas/" + id + "/salud")).andExpect(status().isOk())).toString();
        assertThat(cuerpo + salud).doesNotContain(TOKEN).doesNotContain("pagina-1-xxxxxxxxxxxxxxxx");
        assertThat(meta.suscritas()).hasSize(1); // importar no escribe nada en Meta: solo la suscripción de siempre
    }

    @Test
    @DisplayName("la salud trae la última importación cuando el portero la informa")
    void saludConHistorial() throws Exception {
        String id = conectarInstagram().path("id").asString();
        JsonNode antes = leer(mvc.perform(get(BASE + "/cuentas/" + id + "/salud")).andExpect(status().isOk()));
        assertThat(antes.path("historial").isNull() || antes.path("historial").isMissingNode()).isTrue();

        var h = json.createObjectNode();
        h.put("estado", "ERROR").put("en", "2026-10-16T10:00:00Z").put("conversaciones", 0).put("mensajes", 0)
                .put("aviso", "Falta un permiso para leer mensajes.");
        portero.historial(h);
        JsonNode s = leer(mvc.perform(get(BASE + "/cuentas/" + id + "/salud")).andExpect(status().isOk())).path("historial");
        assertThat(s.path("estado").asString()).isEqualTo("ERROR");
        assertThat(s.path("aviso").asString()).contains("permiso");
        assertThat(s.path("en").asString()).startsWith("2026-10-16T10:00");
    }
}
