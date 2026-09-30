package com.renaser.crm.renaser_crm.agentclient;

import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.CAMPANA;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.CODIGO;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.DESCONOCIDO;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.EVENTO;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.SLUG;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.SLUG_DEL_CONTRATO;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.VARIANTE;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.texto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;

/**
 * Contrato de texto del primer mensaje (constitución VI;
 * {@code specs/001-campanas-landing-html/contracts/bot-texto-campana.md}):
 *
 * <ul>
 *   <li>{@code Hola, quiero mi entrada (<slug>)} sigue igual: lo atiende la inscripción por chat;</li>
 *   <li>{@code (c:<código>)} entra en la campaña, <b>después</b> del slug y antes del menú;</li>
 *   <li>con los dos sufijos gana el slug;</li>
 *   <li>el código no distingue mayúsculas;</li>
 *   <li>un código desconocido es un mensaje sin código (flujo normal);</li>
 *   <li>con {@code renaser.campanas.bot=false}, {@code (c:…)} cae en el flujo de siempre.</li>
 * </ul>
 */
class ContratoTextoBotTest {

    private static final String CON_SLUG = "Hola, quiero mi entrada (" + SLUG + ")";
    private static final String CON_CODIGO = "Hola, quiero info de Riqueza (c:" + CODIGO + ")";

    // ------------------------------------------------------------------ los patrones

    @Test
    @DisplayName("los dos patrones no se pisan: el slug nunca captura (c:…) y el código nunca captura un slug")
    void patronesDisjuntos() {
        assertThat(SLUG_DEL_CONTRATO.matcher("(c:" + CODIGO + ")").find()).isFalse();
        assertThat(OrigenDelContacto.CODIGO.matcher("(" + SLUG + ")").find()).isFalse();
        assertThat(OrigenDelContacto.codigoEn(CON_SLUG)).isEmpty();
        assertThat(OrigenDelContacto.codigoEn(CON_CODIGO)).contains(CODIGO);
        // Sin distinguir mayúsculas, y el código sale siempre en minúsculas.
        assertThat(OrigenDelContacto.codigoEn("HOLA (C:" + CODIGO.toUpperCase() + ")")).contains(CODIGO);
        // Letras que el alfabeto del código excluye (i, l, o, u): no es un código.
        assertThat(OrigenDelContacto.codigoEn("(c:illouuuu)")).isEmpty();
    }

    // ------------------------------------------------------------------ (slug)

    @Test
    @DisplayName("(slug) sigue igual: lo atiende la inscripción por chat y el origen ni se consulta")
    void slugSigueIgual() {
        BotConCampanas bot = new BotConCampanas();
        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, CON_SLUG));

        assertThat(bot.enviados).singleElement().satisfies(e -> {
            assertThat(e.origen()).isEqualTo(OrigenEnvio.INSCRIPCION);
            assertThat(e.texto()).isEqualTo("¿Me dices tu nombre y apellido?");
        });
        assertThat(bot.origenConsultado()).isFalse();
        assertThat(bot.enviados).isEqualTo(enviadosPorElBotAnterior(CON_SLUG));
    }

    // ------------------------------------------------------------------ (c:…)

    @Test
    @DisplayName("(c:…) entra en la campaña: interesado y recorrido con campaña y variante, y la ruta de la campaña")
    void codigoEntraEnLaCampana() {
        BotConCampanas bot = new BotConCampanas();
        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, CON_CODIGO));

        // Primero se le preguntó a la inscripción por (slug): el orden del contrato.
        assertThat(bot.inscripciones).containsExactly(CON_CODIGO);
        verify(bot.interesados).registrar(DESCONOCIDO, EVENTO, InteresadosSink.ORIGEN_MENU,
                InteresadosSink.Temperatura.TIBIO, null, CAMPANA, VARIANTE);
        verify(bot.recorrido).anotar(DESCONOCIDO, EVENTO, null, RecorridoBot.Paso.CAMPANA_ENTRADA, CAMPANA, VARIANTE);

        PeticionEnvio ruta = bot.ultimo();
        assertThat(ruta.origen()).isEqualTo(OrigenEnvio.MENU);
        assertThat(ruta.interactivo().texto()).isEqualTo("¡Bienvenida a Riqueza!");
        assertThat(ruta.interactivo().botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:INSCRIBIRME:" + EVENTO);
    }

    @Test
    @DisplayName("(c:…) con la ruta de la campaña apagada: la tarjeta del evento, con el origen anotado igual")
    void codigoConRutaApagada() {
        BotConCampanas bot = new BotConCampanas();
        bot.rutaActiva = false;
        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, CON_CODIGO));

        verify(bot.recorrido).anotar(DESCONOCIDO, EVENTO, null, RecorridoBot.Paso.CAMPANA_ENTRADA, CAMPANA, VARIANTE);
        assertThat(bot.ultimo().interactivo().texto()).contains("Riqueza");
        assertThat(bot.ultimo().interactivo().botones()).extracting(MensajeInteractivo.Opcion::id)
                .contains("bot:INSCRIBIRME:" + EVENTO);
    }

    @Test
    @DisplayName("con los dos sufijos gana el slug (va primero): ni campaña ni recorrido de campaña")
    void ambosSufijosGanaElSlug() {
        BotConCampanas bot = new BotConCampanas();
        String ambos = "Hola, quiero mi entrada (" + SLUG + ") (c:" + CODIGO + ")";
        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, ambos));

        assertThat(bot.enviados).singleElement().extracting(PeticionEnvio::origen).isEqualTo(OrigenEnvio.INSCRIPCION);
        verify(bot.recorrido, never()).anotar(anyString(), any(), any(), any(), any(), any());
        verify(bot.interesados, never()).registrar(anyString(), any(), anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("el código en mayúsculas entra igual en la campaña")
    void codigoEnMayusculas() {
        BotConCampanas bot = new BotConCampanas();
        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, "HOLA, QUIERO INFO (C:" + CODIGO.toUpperCase() + ")"));

        verify(bot.recorrido).anotar(DESCONOCIDO, EVENTO, null, RecorridoBot.Paso.CAMPANA_ENTRADA, CAMPANA, VARIANTE);
        assertThat(bot.ultimo().interactivo().texto()).isEqualTo("¡Bienvenida a Riqueza!");
    }

    @Test
    @DisplayName("un código desconocido es un mensaje sin código: el flujo normal, igual que el bot anterior")
    void codigoDesconocido() {
        String desconocido = "Hola, quiero info de Riqueza (c:zzzzzzzz)";
        BotConCampanas bot = new BotConCampanas();
        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, desconocido));

        verify(bot.recorrido, never()).anotar(anyString(), any(), any(), eq(RecorridoBot.Paso.CAMPANA_ENTRADA), any(),
                any());
        assertThat(bot.enviados).isEqualTo(enviadosPorElBotAnterior(desconocido));
    }

    // ------------------------------------------------------------------ interruptor apagado

    @Test
    @DisplayName("con renaser.campanas.bot=false, (c:…) cae en el flujo de siempre y el origen ni se consulta")
    void apagadoCaeEnElFlujoDeSiempre() {
        for (String mensaje : List.of(CON_CODIGO, "(C:" + CODIGO.toUpperCase() + ")", "hola", "precio", CON_SLUG)) {
            BotConCampanas bot = new BotConCampanas();
            bot.puente(false).alRecibirMensaje(texto(DESCONOCIDO, mensaje));

            assertThat(bot.origenConsultado()).as(mensaje).isFalse();
            assertThat(bot.enviados).as(mensaje).isEqualTo(enviadosPorElBotAnterior(mensaje));
            verify(bot.recorrido, never()).anotar(anyString(), any(), any(), any(), any(), any());
        }
    }

    /** Lo que habría contestado el bot de antes de V17 al mismo mensaje del mismo número. */
    private static List<PeticionEnvio> enviadosPorElBotAnterior(String mensaje) {
        BotConCampanas anterior = new BotConCampanas();
        anterior.puenteAnterior().alRecibirMensaje(texto(DESCONOCIDO, mensaje));
        assertThat(anterior.origenConsultado()).isFalse();
        return anterior.enviados;
    }
}
