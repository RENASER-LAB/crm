package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer.Falla;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Los límites del texto del flyer (specs/003, FR-002, T012). */
class ContenidoFlyerTest {

    /** Uno válido, del estilo de los de UHGO. */
    private static ContenidoFlyer valido() {
        return new ContenidoFlyer("SESIÓN PRIVADA", "Llevas años decidiendo", "por todos menos por ti",
                "Una tarde para ordenar tus prioridades, para líderes que no paran.", "¿Cuándo fue la última vez?",
                List.of("MENTE", "EMOCIÓN", "RESULTADOS"), List.of("Un plan para tus próximos 90 días", "Tu prioridad, por escrito"),
                "RESERVA TU LUGAR", "Cupos limitados a 30 personas", "Lo que nadie te pregunta");
    }

    private static ContenidoFlyer con(String antetitulo, String titular, List<String> etiquetas, List<String> puntos,
                                      String notaMargen) {
        return new ContenidoFlyer(antetitulo, titular, "por todos menos por ti", "Una tarde para ordenar.", null,
                etiquetas, puntos, "RESERVA TU LUGAR", null, notaMargen);
    }

    private static List<String> camposQueFallan(Runnable crear) {
        ContenidoFlyer.Invalido e = catchThrowableOfType(ContenidoFlyer.Invalido.class, crear::run);
        assertThat(e).as("tenía que fallar").isNotNull();
        return e.fallas().stream().map(Falla::campo).toList();
    }

    @Test
    @DisplayName("uno válido pasa tal cual, y las mayúsculas no se tocan")
    void valida() {
        ContenidoFlyer c = valido();
        assertThat(c.antetitulo()).isEqualTo("SESIÓN PRIVADA");
        assertThat(c.titularAcento()).isEqualTo("por todos menos por ti");
        assertThat(c.puntos()).hasSize(2);
    }

    @Test
    @DisplayName("se limpia: espacios de más, opcionales en blanco a null, sin elementos vacíos")
    void limpieza() {
        ContenidoFlyer c = new ContenidoFlyer("  SESIÓN   PRIVADA ", "Llevas  años", "por ti", "Una tarde.", "   ",
                Arrays.asList(" ", null), Arrays.asList("Un plan", "  "), "RESERVA", "", "\t");
        assertThat(c.antetitulo()).isEqualTo("SESIÓN PRIVADA");
        assertThat(c.titular()).isEqualTo("Llevas años");
        assertThat(c.pregunta()).isNull();
        assertThat(c.etiquetas()).isNull();
        assertThat(c.puntos()).containsExactly("Un plan");
        assertThat(c.pie()).isNull();
        assertThat(c.notaMargen()).isNull();
    }

    @Test
    @DisplayName("los caracteres cuentan como se ven: tildes, ñ y emojis valen uno")
    void caracteresComoSeVen() {
        assertThat(ContenidoFlyer.caracteres("año")).isEqualTo(3);
        assertThat(ContenidoFlyer.caracteres("hola 🙂")).isEqualTo(6);
        assertThat(ContenidoFlyer.caracteres("👨‍👩‍👧")).isEqualTo(1);
        assertThat(ContenidoFlyer.caracteres("é")).isEqualTo(1);

        String cuarentaYCinco = "ñ".repeat(44) + "🙂";
        assertThat(con("SESIÓN PRIVADA", cuarentaYCinco, null, List.of("Un plan"), null).titular()).isEqualTo(cuarentaYCinco);
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", cuarentaYCinco + "x", null, List.of("Un plan"), null)))
                .containsExactly("titular");
    }

    @Test
    @DisplayName("las palabras se separan por espacios, como en UHGO")
    void palabras() {
        assertThat(ContenidoFlyer.cuantasPalabras("auto-liderazgo intensivo")).isEqualTo(2);
        assertThat(ContenidoFlyer.cuantasPalabras("20 años de experiencia")).isEqualTo(4);
        assertThat(ContenidoFlyer.cuantasPalabras("  ")).isZero();

        assertThat(con("JORNADA DE CIERRE", "Titular", null, List.of("Un plan"), "20 años de experiencia").notaMargen())
                .isEqualTo("20 años de experiencia");
        assertThat(camposQueFallan(() -> con("SESIÓN", "Titular", null, List.of("Un plan"), null))).containsExactly("antetitulo");
        assertThat(camposQueFallan(() -> con("UNA SESIÓN MUY PRIVADA", "Titular", null, List.of("Un plan"), null)))
                .containsExactly("antetitulo");
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", null, List.of("Un plan"), "Dos palabras")))
                .containsExactly("notaMargen");
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", null, List.of("Un plan"),
                "una nota de seis palabras aquí"))).containsExactly("notaMargen");
    }

    @Test
    @DisplayName("etiquetas: hasta 4, de una palabra cada una, y dice cuál falla")
    void etiquetas() {
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", List.of("A", "B", "C", "D", "E"),
                List.of("Un plan"), null))).containsExactly("etiquetas");
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", List.of("MENTE", "MENTE SANA"),
                List.of("Un plan"), null))).containsExactly("etiquetas[1]");
    }

    @Test
    @DisplayName("puntos: 1 o 2, de hasta 46 caracteres cada uno")
    void puntos() {
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", null, null, null))).containsExactly("puntos");
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", null, List.of("a", "b", "c"), null)))
                .containsExactly("puntos");
        assertThat(camposQueFallan(() -> con("SESIÓN PRIVADA", "Titular", null, List.of("Un plan", "x".repeat(47)), null)))
                .containsExactly("puntos[1]");
    }

    @Test
    @DisplayName("todos los fallos salen a la vez, con su campo y un mensaje claro; es un 422")
    void todosALaVez() {
        ContenidoFlyer.Invalido e = catchThrowableOfType(ContenidoFlyer.Invalido.class, () ->
                new ContenidoFlyer(null, "x".repeat(46), "acento", "y".repeat(101), "z".repeat(71), null,
                        List.of("Un plan"), "w".repeat(31), "p".repeat(61), null));
        assertThat(e).isInstanceOf(DatoNoProcesableException.class);
        assertThat(e.fallas()).extracting(Falla::campo)
                .containsExactly("antetitulo", "titular", "bajada", "pregunta", "accion", "pie");
        assertThat(e.fallas().getFirst().mensaje()).isEqualTo("El antetítulo no puede ir vacío.");
        assertThat(e.fallas().get(1).mensaje()).isEqualTo("El titular admite hasta 45 caracteres (tiene 46).");
        assertThat(e.getMessage()).contains("El titular admite hasta 45").contains("El pie admite hasta 60");
    }

    @Test
    @DisplayName("viaja como JSON con los nombres del contrato, y al leerlo se vuelve a comprobar")
    void json() {
        JsonMapper json = JsonMapper.builder().build();
        String texto = json.writeValueAsString(valido());
        assertThat(texto).contains("\"antetitulo\"", "\"titularAcento\"", "\"notaMargen\"", "\"puntos\"");
        assertThat(json.readValue(texto, ContenidoFlyer.class)).isEqualTo(valido());

        String malo = texto.replace("\"RESERVA TU LUGAR\"", "\"" + "w".repeat(31) + "\"");
        Throwable e = catchThrowableOfType(RuntimeException.class, () -> json.readValue(malo, ContenidoFlyer.class));
        assertThat(e).hasRootCauseInstanceOf(ContenidoFlyer.Invalido.class);
    }
}
