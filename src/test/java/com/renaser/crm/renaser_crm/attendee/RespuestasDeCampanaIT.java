package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.campanas.PruebaDeRutasDeCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;

/**
 * Regresión de V17 (T039): una respuesta de la ruta de una campaña lleva el {@code evento_id} de su
 * campaña, y aun así <b>nunca</b> aparece en lo que el bot lee del evento ni en lo que la consola
 * lista del evento. Quien no viene de la campaña ve la ruta del evento de siempre.
 */
class RespuestasDeCampanaIT extends PruebaDeRutasDeCampana {

    @Autowired private RespuestasDelBot bot;
    @Autowired private RespuestasBotSource fuente;

    private Evento evento;
    private Campana campana;

    @BeforeEach
    void preparar() {
        evento = crearEvento("resp-camp-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        crearDiaFuturo(evento);
        campana = campana(evento, null, "Riqueza");
    }

    @Test
    @DisplayName("la respuesta de una campaña no aparece en deEvento, entradasDeEvento, generales ni listar del evento")
    void laRutaDeCampanaNoSeCuelaEnElEvento() {
        UUID delEvento = entrada(null, "Precio", "precio");
        UUID deCampana = entrada(campana.getId(), "Precio", "precio"); // mismas palabras: otro grupo
        UUID general = bot.crear(new RespuestasDelBot.Datos(null, "Horario de atención", List.of("horario"),
                "De 9 a 6", List.of(), true)).respuesta().id();

        assertThat(fuente.deEvento(evento.getId())).extracting(RespuestaBot::id).containsExactly(delEvento);
        assertThat(fuente.entradasDeEvento(evento.getId())).extracting(RespuestaBot::id).containsExactly(delEvento);
        assertThat(fuente.generales()).extracting(RespuestaBot::id).containsExactly(general);
        assertThat(bot.listar(evento.getId())).extracting(f -> f.respuesta().id()).containsExactly(delEvento);
        assertThat(bot.listar(null)).extracting(f -> f.respuesta().id()).containsExactly(general);

        assertThat(bot.deCampana(campana.getId())).extracting(RespuestaBot::id).containsExactly(deCampana);
        assertThat(bot.entradasDeCampana(campana.getId())).extracting(RespuestaBot::id).containsExactly(deCampana);
        assertThat(bot.listarDeCampana(campana.getId())).singleElement()
                .satisfies(f -> {
                    assertThat(f.campanaId()).isEqualTo(campana.getId());
                    assertThat(f.respuesta().eventoId()).isEqualTo(evento.getId());
                });
        // Un botón sigue pudiendo abrirla por id: así se navega la ruta.
        assertThat(fuente.porId(deCampana)).isPresent();
    }

    @Test
    @DisplayName("la ruta del evento y la de la campaña no se cruzan con botones")
    void botonesQueCruzanRutasSeRechazan() {
        UUID deCampana = entrada(campana.getId(), "Qué incluye", "incluye");
        UUID delEvento = entrada(null, "Cómo llegar", "llegar");

        assertThatThrownBy(() -> bot.crear(new RespuestasDelBot.Datos(evento.getId(), "Ver más", List.of("ver mas"),
                "Mira", List.of(new Boton("Incluye", Accion.RESPUESTA, deCampana)), true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ruta de una campaña");
        assertThatThrownBy(() -> bot.crear(new RespuestasDelBot.Datos(evento.getId(), "Ver más", List.of("ver mas"),
                "Mira", List.of(new Boton("Llegar", Accion.RESPUESTA, delEvento)), true, false, campana.getId())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("otra ruta");
    }

    @Test
    @DisplayName("una respuesta de campaña sin el evento de su campaña se rechaza")
    void campanaSinEvento() {
        assertThatThrownBy(() -> bot.crear(new RespuestasDelBot.Datos(null, "Hola", List.of("hola campaña"), "Hola",
                List.of(), true, true, campana.getId())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("copiar la ruta del evento: borradores apagados, botones a sus copias, y copiar dos veces no duplica")
    void copiarDelEvento() {
        UUID paso2 = bot.crear(new RespuestasDelBot.Datos(evento.getId(), "Qué incluye", List.of("incluye"),
                "Todo", List.of(), true, false)).respuesta().id();
        UUID entrada =bot.crear(new RespuestasDelBot.Datos(evento.getId(), "Bienvenida", List.of("bienvenida"),
                "Hola", List.of(new Boton("Qué incluye", Accion.RESPUESTA, paso2),
                        new Boton("Inscribirme", Accion.INSCRIBIRME, null)), true, true)).respuesta().id();

        List<RespuestasDelBot.Ficha> copiadas = bot.copiarDelEvento(campana.getId(), evento.getId());

        assertThat(copiadas).hasSize(2).allSatisfy(f -> {
            assertThat(f.borrador()).isTrue();
            assertThat(f.activo()).isFalse();
            assertThat(f.campanaId()).isEqualTo(campana.getId());
            assertThat(f.respuesta().eventoId()).isEqualTo(evento.getId());
            assertThat(f.respuesta().id()).isNotIn(paso2, entrada);
        });
        RespuestasDelBot.Ficha bienvenida = copiadas.stream()
                .filter(f -> f.respuesta().titulo().equals("Bienvenida")).findFirst().orElseThrow();
        UUID copiaPaso2 = copiadas.stream().filter(f -> f.respuesta().titulo().equals("Qué incluye"))
                .findFirst().orElseThrow().respuesta().id();
        assertThat(bienvenida.respuesta().inicio()).isTrue();
        assertThat(bienvenida.respuesta().botones()).extracting(Boton::destino).containsExactly(copiaPaso2, null);

        // Nada cambió en el bot: los borradores están apagados y el evento sigue igual.
        assertThat(bot.entradasDeCampana(campana.getId())).isEmpty();
        assertThat(fuente.deEvento(evento.getId())).extracting(RespuestaBot::id).containsExactlyInAnyOrder(paso2, entrada);

        assertThat(bot.copiarDelEvento(campana.getId(), evento.getId())).isEmpty();
        assertThat(bot.activarBorradores(evento.getId(), campana.getId()).activadas()).hasSize(2);
        assertThat(bot.entradasDeCampana(campana.getId())).extracting(RespuestaBot::titulo).containsExactly("Bienvenida");
        assertThat(fuente.entradasDeEvento(evento.getId())).extracting(RespuestaBot::id).containsExactly(entrada);
    }

    /** Una respuesta de entrada activa, del evento ({@code campanaId} null) o de la ruta de la campaña. */
    private UUID entrada(UUID campanaId, String titulo, String disparador) {
        return bot.crear(new RespuestasDelBot.Datos(evento.getId(), titulo, List.of(disparador), "Texto de " + titulo,
                List.of(), true, true, campanaId)).respuesta().id();
    }
}
