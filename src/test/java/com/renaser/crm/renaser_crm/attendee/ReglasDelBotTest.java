package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.MenuBot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Los límites de WhatsApp y lo mínimo para el runtime, sin base. */
class ReglasDelBotTest {

    private static Boton boton(String titulo) {
        return new Boton(titulo, Accion.MENU, null);
    }

    @Test
    @DisplayName("el menu por defecto cumple sus propias reglas")
    void menuPorDefectoValido() {
        MenuBot defecto = RespuestasDelBot.MENU_POR_DEFECTO;
        assertThat(ReglasDelBot.menu(defecto.saludo(), defecto.opciones())).isEqualTo(defecto);
        assertThat(defecto.saludo()).contains("{nombre}");
        assertThat(defecto.opciones()).extracting(Boton::accion)
                .containsExactly(Accion.PROXIMOS_EVENTOS, Accion.UBICACION, Accion.HABLAR_CON_PERSONA);
    }

    @Test
    @DisplayName("menu: saludo obligatorio, entre 1 y 10 opciones")
    void limitesDelMenu() {
        assertThatThrownBy(() -> ReglasDelBot.menu("  ", List.of(boton("Hola"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("saludo");
        assertThatThrownBy(() -> ReglasDelBot.menu("Hola", List.of()))
                .hasMessageContaining("al menos una opción");
        List<Boton> once = IntStream.range(0, 11).mapToObj(i -> boton("Opción " + i)).toList();
        assertThatThrownBy(() -> ReglasDelBot.menu("Hola", once)).hasMessageContaining("hasta 10");
        assertThat(ReglasDelBot.menu("Hola", once.subList(0, 10)).opciones()).hasSize(10);
    }

    @Test
    @DisplayName("boton: 1 a 20 caracteres contando un emoji como uno, sin repetidos y con accion")
    void limitesDeBoton() {
        assertThat(ReglasDelBot.botonesDeRespuesta(List.of(boton("🙋 Hablar con alguien")))).hasSize(1);
        assertThatThrownBy(() -> ReglasDelBot.botonesDeRespuesta(List.of(boton("Un texto demasiado largo"))))
                .hasMessageContaining("pasa de 20");
        assertThatThrownBy(() -> ReglasDelBot.botonesDeRespuesta(List.of(boton(" "))))
                .hasMessageContaining("necesita un texto");
        assertThatThrownBy(() -> ReglasDelBot.botonesDeRespuesta(List.of(boton("Sí"), boton("si"))))
                .hasMessageContaining("no pueden decir lo mismo");
        assertThatThrownBy(() -> ReglasDelBot.botonesDeRespuesta(List.of(new Boton("Ver", null, null))))
                .hasMessageContaining("qué hace");
        assertThatThrownBy(() -> ReglasDelBot.botonesDeRespuesta(
                List.of(boton("A"), boton("B"), boton("C"), boton("D"))))
                .hasMessageContaining("hasta 3 botones");
    }

    @Test
    @DisplayName("boton RESPUESTA necesita destino; los demas lo pierden")
    void destino() {
        assertThatThrownBy(() -> ReglasDelBot.botonesDeRespuesta(List.of(new Boton("Ver más", Accion.RESPUESTA, null))))
                .hasMessageContaining("qué respuesta mostrar");
        List<Boton> limpios = ReglasDelBot.botonesDeRespuesta(List.of(new Boton("  Menú ", Accion.MENU, UUID.randomUUID())));
        assertThat(limpios).containsExactly(new Boton("Menú", Accion.MENU, null));
    }

    @Test
    @DisplayName("texto: 1 a 1024 caracteres")
    void texto() {
        assertThatThrownBy(() -> ReglasDelBot.texto("")).hasMessageContaining("no puede ir vacío");
        assertThat(ReglasDelBot.texto(" x".repeat(512))).hasSize(1023);
        assertThatThrownBy(() -> ReglasDelBot.texto("x".repeat(1025))).hasMessageContaining("1024");
    }

    @Test
    @DisplayName("disparadores: al menos uno, hasta 60 caracteres, sin repetidos por tildes o mayusculas")
    void disparadores() {
        assertThat(ReglasDelBot.disparadores(Arrays.asList(" Precio ", "precio", "¿Cuánto cuesta?", "", null,
                "cuanto  CUESTA")))
                .containsExactly("Precio", "¿Cuánto cuesta?");
        assertThatThrownBy(() -> ReglasDelBot.disparadores(List.of(" ", "")))
                .hasMessageContaining("al menos una palabra");
        assertThatThrownBy(() -> ReglasDelBot.disparadores(List.of("x".repeat(61))))
                .hasMessageContaining("hasta 60");
        List<String> muchos = new ArrayList<>();
        IntStream.range(0, 31).forEach(i -> muchos.add("palabra " + i));
        assertThatThrownBy(() -> ReglasDelBot.disparadores(muchos)).hasMessageContaining("hasta 30");
    }

    @Test
    @DisplayName("normalizar: sin mayusculas, tildes ni signos")
    void normalizar() {
        assertThat(RespuestasDelBot.normalizar("¿Cuánto CUESTA?")).isEqualTo("cuanto cuesta");
        assertThat(RespuestasDelBot.normalizar("  Ubicación!! ")).isEqualTo("ubicacion");
    }

    @Test
    @DisplayName("titulo de la respuesta: obligatorio y corto")
    void titulo() {
        assertThatThrownBy(() -> ReglasDelBot.titulo(null)).hasMessageContaining("título");
        assertThatThrownBy(() -> ReglasDelBot.titulo("x".repeat(81))).hasMessageContaining("80");
        assertThat(ReglasDelBot.titulo(" Precios ")).isEqualTo("Precios");
    }
}
