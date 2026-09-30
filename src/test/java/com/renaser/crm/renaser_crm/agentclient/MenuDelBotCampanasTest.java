package com.renaser.crm.renaser_crm.agentclient;

import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.CAMPANA;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.DESCONOCIDO;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.EVENTO;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.VARIANTE;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.boton;
import static com.renaser.crm.renaser_crm.agentclient.BotConCampanas.texto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;

/**
 * {@code MenuDelBot} sin código y con {@code renaser.campanas.bot=true} (T043): la ruta de la campaña
 * de origen va primero, un saludo sin rastro recibe los próximos eventos y «Inscribirme» lleva la
 * campaña a la inscripción por chat. Con el interruptor apagado, nada de esto se consulta.
 */
class MenuDelBotCampanasTest {

    private static final String ATRIBUIDO = "+51900000010";

    @Test
    @DisplayName("quien viene de una campaña con ruta dice hola: las entradas de la ruta, no el menú general")
    void saludoConCampanaRecibeLaRuta() {
        BotConCampanas bot = new BotConCampanas();
        bot.historia.put(ATRIBUIDO, bot.atribuido());

        bot.puente(true).alRecibirMensaje(texto(ATRIBUIDO, "hola"));

        assertThat(bot.ultimo().interactivo().texto()).isEqualTo("¡Bienvenida a Riqueza!");
        verify(bot.recorrido).anotar(ATRIBUIDO, EVENTO, BotConCampanas.BIENVENIDA.id(), RecorridoBot.Paso.FLUJO,
                CAMPANA, VARIANTE);
    }

    @Test
    @DisplayName("con la ruta apagada, quien viene de la campaña recibe el menú de siempre")
    void saludoConRutaApagada() {
        BotConCampanas bot = new BotConCampanas();
        bot.rutaActiva = false;
        bot.historia.put(ATRIBUIDO, bot.atribuido());

        bot.puente(true).alRecibirMensaje(texto(ATRIBUIDO, "hola"));

        assertThat(bot.ultimo().interactivo().botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:PROXIMOS_EVENTOS", "bot:UBICACION", "bot:HABLAR_CON_PERSONA");
    }

    @Test
    @DisplayName("un saludo sin código ni rastro: los próximos eventos, y se anota PROXIMOS_OFRECIDOS")
    void saludoSinRastroRecibeProximos() {
        BotConCampanas bot = new BotConCampanas();

        bot.puente(true).alRecibirMensaje(texto(DESCONOCIDO, "Hola"));

        MensajeInteractivo lista = bot.ultimo().interactivo();
        assertThat(lista.filas()).extracting(MensajeInteractivo.Opcion::id)
                .contains("bot:EVENTO:" + EVENTO).hasSize(2);
        verify(bot.recorrido).anotar(DESCONOCIDO, null, null, RecorridoBot.Paso.PROXIMOS_OFRECIDOS);
    }

    @Test
    @DisplayName("lo que escribe se busca primero en la ruta de su campaña; con la ruta apagada, en la del evento")
    void respuestaDeLaRutaPrimero() {
        BotConCampanas conRuta = new BotConCampanas();
        conRuta.historia.put(ATRIBUIDO, conRuta.atribuido());
        conRuta.puente(true).alRecibirMensaje(texto(ATRIBUIDO, "¿cuál es el precio?"));
        assertThat(conRuta.ultimo().texto()).isEqualTo("Para ti, 5 soles (campaña)");

        BotConCampanas sinRuta = new BotConCampanas();
        sinRuta.rutaActiva = false;
        sinRuta.historia.put(ATRIBUIDO, sinRuta.atribuido());
        sinRuta.puente(true).alRecibirMensaje(texto(ATRIBUIDO, "¿cuál es el precio?"));
        assertThat(sinRuta.ultimo().texto()).isEqualTo("Cuesta 10 soles (evento)");
    }

    @Test
    @DisplayName("«Inscribirme» desde la campaña pasa el origen a la inscripción por chat y anota el paso con campaña")
    void inscribirmeLlevaElOrigen() {
        BotConCampanas bot = new BotConCampanas();
        bot.historia.put(ATRIBUIDO, bot.atribuido());

        bot.puente(true).alRecibirMensaje(boton(ATRIBUIDO, "bot:INSCRIBIRME:" + EVENTO));

        assertThat(bot.inscripciones).containsExactly("Quiero mi entrada (" + BotConCampanas.SLUG + ")");
        assertThat(bot.origenesDeInscripcion).containsExactly(bot.atribuido());
        verify(bot.recorrido).anotar(ATRIBUIDO, EVENTO, null, RecorridoBot.Paso.INSCRIBIRME, CAMPANA, VARIANTE);
    }

    @Test
    @DisplayName("interruptor apagado: el mismo saludo, la misma respuesta y la misma inscripción que antes, sin consultar el origen")
    void apagadoEsElBotDeAntes() {
        for (var mensaje : java.util.List.of(texto(ATRIBUIDO, "hola"), texto(ATRIBUIDO, "¿cuál es el precio?"),
                boton(ATRIBUIDO, "bot:INSCRIBIRME:" + EVENTO), texto(DESCONOCIDO, "Hola"))) {
            BotConCampanas apagado = new BotConCampanas();
            apagado.historia.put(ATRIBUIDO, apagado.atribuido());
            apagado.puente(false).alRecibirMensaje(mensaje);

            BotConCampanas anterior = new BotConCampanas();
            anterior.puenteAnterior().alRecibirMensaje(mensaje);

            assertThat(apagado.origenConsultado()).isFalse();
            assertThat(apagado.enviados).isEqualTo(anterior.enviados);
            assertThat(apagado.inscripciones).isEqualTo(anterior.inscripciones);
            assertThat(apagado.origenesDeInscripcion).isEmpty();
        }
    }
}
