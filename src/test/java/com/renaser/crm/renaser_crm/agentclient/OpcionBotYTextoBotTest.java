package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.agentclient.application.OpcionBot;
import com.renaser.crm.renaser_crm.agentclient.application.OpcionBot.Paso;
import com.renaser.crm.renaser_crm.agentclient.application.TextoBot;
import com.renaser.crm.renaser_crm.whatsapp.domain.BotonId;

/** Los ids que viajan en los botones y cómo se reconoce lo que escribe la persona. */
class OpcionBotYTextoBotTest {

    private static final UUID ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Test
    @DisplayName("cada opción vuelve a leerse igual que se escribió")
    void idDeIdaYVuelta() {
        for (Paso paso : Paso.values()) {
            OpcionBot conId = OpcionBot.de(paso, ID);
            assertThat(OpcionBot.leer(conId.id())).contains(conId);
        }
        assertThat(OpcionBot.de(Paso.MENU).id()).isEqualTo("bot:MENU");
        assertThat(OpcionBot.de(Paso.EVENTO, ID).id()).isEqualTo("bot:EVENTO:" + ID);
        assertThat(OpcionBot.leer("bot:UBICACION")).contains(OpcionBot.de(Paso.UBICACION));
    }

    @Test
    @DisplayName("un id roto no se entiende: accion inventada, uuid malo, partes de mas o respuesta sin id")
    void idsIlegibles() {
        assertThat(OpcionBot.leer("bot:BAILAR")).isEmpty();
        assertThat(OpcionBot.leer("bot:EVENTO:no-es-uuid")).isEmpty();
        assertThat(OpcionBot.leer("bot:EVENTO:" + ID + ":x")).isEmpty();
        assertThat(OpcionBot.leer("bot:RESPUESTA")).isEmpty();
        assertThat(OpcionBot.leer("bot:EVENTO")).isEmpty();
        assertThat(OpcionBot.leer("bot:")).isEmpty();
        assertThat(OpcionBot.leer("bot:menu")).isEmpty();
        assertThat(OpcionBot.leer("CONFIRMO")).isEmpty();
        assertThat(OpcionBot.leer(null)).isEmpty();
    }

    @Test
    @DisplayName("ningun id del bot se confunde con CONFIRMO o NO_PODRE")
    void noPisaLosBotonesReservados() {
        for (Paso paso : Paso.values()) {
            String id = OpcionBot.de(paso, ID).id();
            assertThat(BotonId.esConfirmo(id)).isFalse();
            assertThat(BotonId.esNoPodre(id)).isFalse();
        }
    }

    @Test
    @DisplayName("normalizar: minusculas, sin tildes, sin emojis ni puntuacion")
    void normalizar() {
        assertThat(TextoBot.normalizar("¡Hola! 👋")).isEqualTo("hola");
        assertThat(TextoBot.normalizar("  Buenos   DÍAS... ")).isEqualTo("buenos dias");
        assertThat(TextoBot.normalizar("¿Cómo llegó, señor?")).isEqualTo("como llego senor");
        assertThat(TextoBot.normalizar(null)).isEmpty();
    }

    @Test
    @DisplayName("saludos y palabras de menu, pero no una pregunta que empieza con hola")
    void saludos() {
        assertThat(TextoBot.esSaludo("Hola")).isTrue();
        assertThat(TextoBot.esSaludo("holi 😊")).isTrue();
        assertThat(TextoBot.esSaludo("Buenas noches!!")).isTrue();
        assertThat(TextoBot.esSaludo("MENÚ")).isTrue();
        assertThat(TextoBot.esSaludo("ayuda")).isTrue();
        assertThat(TextoBot.esSaludo("hola, ¿dónde es el evento?")).isFalse();
        assertThat(TextoBot.esSaludo("")).isFalse();
    }

    @Test
    @DisplayName("un disparador es la frase entera y con palabras completas")
    void disparadores() {
        assertThat(TextoBot.contieneFrase("¿Cuál es el PRECIO?", "precio")).isTrue();
        assertThat(TextoBot.contieneFrase("hola, como llego?", "cómo llego")).isTrue();
        assertThat(TextoBot.contieneFrase("te aprecio mucho", "precio")).isFalse();
        assertThat(TextoBot.contieneFrase("como es que llego", "como llego")).isFalse();
        assertThat(TextoBot.contieneFrase("precio", "  ")).isFalse();
    }
}
