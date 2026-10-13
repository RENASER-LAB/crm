package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.AjustesDeBloque.Maquetado;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer.Falla;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Validar, normalizar y comparar la maquetación de un formato (specs/005, T015, research R1). */
class AjustesDeBloqueTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode json(String texto) {
        return JSON.readTree(texto);
    }

    private static Maquetado valida(String bloques) {
        return AjustesDeBloque.validar(json(bloques), null);
    }

    private static java.util.List<String> fallas(String bloques, String fondo) {
        ContenidoFlyer.Invalido e = catchThrowableOfType(ContenidoFlyer.Invalido.class,
                () -> AjustesDeBloque.validar(json(bloques), fondo));
        assertThat(e).as("tenía que fallar: " + bloques).isNotNull();
        return e.fallas().stream().map(Falla::campo).toList();
    }

    @Test
    @DisplayName("el ejemplo de data-model.md pasa, normalizado: claves ordenadas, colores en minúsculas y enteros sin decimales")
    void ejemplo() {
        Maquetado m = AjustesDeBloque.validar(json("""
                {"titular":{"x":96,"y":410.0,"escala":1.15,"colores":["#F3F7F1","#e0b85a"],"letra":"PLAYFAIR"},
                 "boton":{"x":96,"y":1180,"colores":["#e0b85a","#14110d"]},
                 "foto":{"x":0,"y":0,"ancho":540,"alto":1350}}"""), "#14110D");

        assertThat(m.json()).isEqualTo("{\"boton\":{\"colores\":[\"#e0b85a\",\"#14110d\"],\"x\":96,\"y\":1180},"
                + "\"foto\":{\"alto\":1350,\"ancho\":540,\"x\":0,\"y\":0},"
                + "\"titular\":{\"colores\":[\"#f3f7f1\",\"#e0b85a\"],\"escala\":1.15,\"letra\":\"PLAYFAIR\",\"x\":96,\"y\":410}}");
        assertThat(m.fondo()).isEqualTo("#14110d");
        assertThat(m.bloques()).containsOnlyKeys("boton", "foto", "titular");
        assertThat(m.vacio()).isFalse();
    }

    @Test
    @DisplayName("un bloque sin campos, o nulo, se quita; {} y fondo nulo es la del diseño")
    void vacios() {
        Maquetado m = valida("{\"titular\":{},\"pie\":null,\"nota\":{\"x\":null}}");
        assertThat(m.json()).isEqualTo("{}");
        assertThat(m.vacio()).isTrue();
        assertThat(m.huella()).isEqualTo(AjustesDeBloque.DEL_DISENO.huella());
    }

    @Test
    @DisplayName("la huella: la misma maquetación escrita de otra forma da la misma; otro fondo, otra")
    void huella() {
        Maquetado a = valida("{\"titular\":{\"y\":410,\"x\":96.0,\"colores\":[\"#AABBCC\"]},\"pie\":{}}");
        Maquetado b = valida("{\"titular\":{\"colores\":[\"#aabbcc\"],\"x\":96,\"y\":410}}");
        assertThat(a.huella()).isEqualTo(b.huella()).hasSize(64);
        assertThat(AjustesDeBloque.validar(json("{\"titular\":{\"x\":96,\"y\":410,\"colores\":[\"#aabbcc\"]}}"), "#000000")
                .huella()).isNotEqualTo(a.huella());
        assertThat(valida("{\"titular\":{\"x\":-0.0}}").huella()).isEqualTo(valida("{\"titular\":{\"x\":0}}").huella());
    }

    @Test
    @DisplayName("solo los 15 bloques de R1 y los 7 campos de un ajuste")
    void clavesYCampos() {
        for (String id : AjustesDeBloque.BLOQUES) {
            assertThat(valida("{\"" + id + "\":{\"x\":1}}").bloques()).containsOnlyKeys(id);
        }
        assertThat(AjustesDeBloque.BLOQUES).hasSize(15);
        assertThat(fallas("{\"qr\":{\"x\":1}}", null)).containsExactly("bloques.qr");
        assertThat(fallas("{\"titular\":{\"x\":1,\"rotacion\":45}}", null)).containsExactly("bloques.titular.rotacion");
        assertThat(fallas("{\"titular\":[1,2]}", null)).containsExactly("bloques.titular");
        assertThat(fallas("[]", null)).containsExactly("bloques");
        assertThat(catchThrowableOfType(ContenidoFlyer.Invalido.class, () -> AjustesDeBloque.validar(null, null))
                .fallas()).extracting(Falla::campo).containsExactly("bloques");
    }

    @Test
    @DisplayName("x e y de −2160 a 3840, incluidos los extremos")
    void coordenadas() {
        assertThat(valida("{\"titular\":{\"x\":-2160,\"y\":3840}}").bloques()).containsKey("titular");
        assertThat(fallas("{\"titular\":{\"x\":-2160.5}}", null)).containsExactly("bloques.titular.x");
        assertThat(fallas("{\"titular\":{\"y\":3840.01}}", null)).containsExactly("bloques.titular.y");
        assertThat(fallas("{\"titular\":{\"x\":\"96\"}}", null)).containsExactly("bloques.titular.x");
    }

    @Test
    @DisplayName("escala de 0,2 a 5, y nunca en la foto")
    void escala() {
        assertThat(valida("{\"titular\":{\"escala\":0.2},\"boton\":{\"escala\":5}}").bloques()).hasSize(2);
        assertThat(fallas("{\"titular\":{\"escala\":0.19}}", null)).containsExactly("bloques.titular.escala");
        assertThat(fallas("{\"titular\":{\"escala\":5.01}}", null)).containsExactly("bloques.titular.escala");
        assertThat(fallas("{\"foto\":{\"escala\":1}}", null)).containsExactly("bloques.foto.escala");
    }

    @Test
    @DisplayName("ancho y alto de 40 a 3840, y solo en la foto")
    void tamanoDeLaFoto() {
        assertThat(valida("{\"foto\":{\"ancho\":40,\"alto\":3840}}").bloques()).containsKey("foto");
        assertThat(fallas("{\"foto\":{\"ancho\":39.9}}", null)).containsExactly("bloques.foto.ancho");
        assertThat(fallas("{\"foto\":{\"alto\":3841}}", null)).containsExactly("bloques.foto.alto");
        assertThat(fallas("{\"titular\":{\"ancho\":500}}", null)).containsExactly("bloques.titular.ancho");
        assertThat(fallas("{\"boton\":{\"alto\":100}}", null)).containsExactly("bloques.boton.alto");
    }

    @Test
    @DisplayName("colores: de 1 a 4, cada uno #RRGGBB")
    void colores() {
        assertThat(valida("{\"tarjeta\":{\"colores\":[\"#000000\",\"#FFFFFF\",\"#abcdef\",\"#123456\"]}}")
                .bloques().get("tarjeta").colores()).containsExactly("#000000", "#ffffff", "#abcdef", "#123456");
        assertThat(fallas("{\"tarjeta\":{\"colores\":[]}}", null)).containsExactly("bloques.tarjeta.colores");
        assertThat(fallas("{\"tarjeta\":{\"colores\":[\"#000000\",\"#000000\",\"#000000\",\"#000000\",\"#000000\"]}}", null))
                .containsExactly("bloques.tarjeta.colores");
        assertThat(fallas("{\"tarjeta\":{\"colores\":[\"#000000\",\"red\",\"#12345\",\"#1234567\"]}}", null))
                .containsExactly("bloques.tarjeta.colores[1]", "bloques.tarjeta.colores[2]", "bloques.tarjeta.colores[3]");
        assertThat(fallas("{\"tarjeta\":{\"colores\":\"#000000\"}}", null)).containsExactly("bloques.tarjeta.colores");
    }

    @Test
    @DisplayName("letra: GEIST, INSTRUMENT_SERIF o PLAYFAIR, y la foto no tiene")
    void letra() {
        assertThat(valida("{\"titular\":{\"letra\":\"GEIST\"},\"bajada\":{\"letra\":\"INSTRUMENT_SERIF\"},"
                + "\"pie\":{\"letra\":\"PLAYFAIR\"}}").bloques()).hasSize(3);
        assertThat(fallas("{\"titular\":{\"letra\":\"geist\"}}", null)).containsExactly("bloques.titular.letra");
        assertThat(fallas("{\"titular\":{\"letra\":\"COMIC_SANS\"}}", null)).containsExactly("bloques.titular.letra");
        assertThat(fallas("{\"foto\":{\"letra\":\"GEIST\"}}", null)).containsExactly("bloques.foto.letra");
    }

    @Test
    @DisplayName("fondo: nulo o #RRGGBB")
    void fondo() {
        assertThat(AjustesDeBloque.validar(json("{}"), "#ABCDEF").fondo()).isEqualTo("#abcdef");
        assertThat(AjustesDeBloque.validar(json("{}"), null).fondo()).isNull();
        assertThat(fallas("{}", "azul")).containsExactly("fondo");
        assertThat(fallas("{}", "")).containsExactly("fondo");
    }

    @Test
    @DisplayName("todos los fallos a la vez, no solo el primero")
    void todosALaVez() {
        assertThat(fallas("{\"qr\":{},\"titular\":{\"x\":9999,\"escala\":0},\"foto\":{\"escala\":1}}", "rojo"))
                .containsExactlyInAnyOrder("bloques.qr", "bloques.titular.x", "bloques.titular.escala",
                        "bloques.foto.escala", "fondo");
    }

    @Test
    @DisplayName("el JSON tiene como máximo 16 KB")
    void limite() {
        // Un texto larguísimo dentro de un bloque: se mide el JSON entero tal como llega.
        String largo = "{\"titular\":{\"x\":1},\"pie\":{\"letra\":\"" + "G".repeat(AjustesDeBloque.MAX_BYTES) + "\"}}";
        ContenidoFlyer.Invalido e = catchThrowableOfType(ContenidoFlyer.Invalido.class,
                () -> AjustesDeBloque.validar(json(largo), null));
        assertThat(e.fallas()).singleElement().satisfies(f -> {
            assertThat(f.campo()).isEqualTo("bloques");
            assertThat(f.mensaje()).contains("16 KB");
        });

        // Justo en el límite (16 384 bytes) no falla por el tamaño, sino por la letra.
        String cabeza = "{\"titular\":{\"letra\":\"";
        String cola = "\"}}";
        String enElLimite = cabeza + "G".repeat(AjustesDeBloque.MAX_BYTES - cabeza.length() - cola.length()) + cola;
        assertThat(enElLimite.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(AjustesDeBloque.MAX_BYTES);
        assertThat(fallas(enElLimite, null)).containsExactly("bloques.titular.letra");
    }

    @Test
    @DisplayName("bloques cambiados frente a la fila anterior: sitio, escala, tamaño, color, letra y fondo, en orden de lectura")
    void cambiados() {
        Maquetado antes = AjustesDeBloque.validar(json("""
                {"titular":{"x":96,"y":410},"boton":{"colores":["#000000"]},"foto":{"ancho":540,"alto":1350}}"""), null);
        Maquetado despues = AjustesDeBloque.validar(json("""
                {"titular":{"x":100,"y":410,"escala":1.2},"boton":{"colores":["#000000"],"letra":"GEIST"},
                 "foto":{"ancho":600,"alto":1350},"pie":{"colores":["#ffffff"]}}"""), "#101010");

        assertThat(AjustesDeBloque.cambiados(antes, despues))
                .containsExactly("titular (sitio, escala)", "boton (letra)", "pie (color)", "foto (tamaño)", "fondo");
        assertThat(AjustesDeBloque.cambiados(despues, despues)).isEmpty();
        // Restablecer un bloque también es un cambio: vuelve a lo del diseño.
        assertThat(AjustesDeBloque.cambiados(antes, AjustesDeBloque.DEL_DISENO))
                .containsExactly("titular (sitio)", "boton (color)", "foto (tamaño)");
    }

    @Test
    @DisplayName("leer lo guardado da lo mismo que se validó")
    void leer() {
        Maquetado m = AjustesDeBloque.validar(json("{\"titular\":{\"x\":96.5,\"escala\":1.15}}"), "#abcdef");
        Maquetado leida = AjustesDeBloque.leer(m.json(), m.fondo());
        assertThat(leida).isEqualTo(m);
        assertThat(AjustesDeBloque.leer("{}", null)).isEqualTo(AjustesDeBloque.DEL_DISENO);
    }
}
