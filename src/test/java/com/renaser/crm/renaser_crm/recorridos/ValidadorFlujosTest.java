package com.renaser.crm.renaser_crm.recorridos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Spec 039, C-08: una prueba por regla de FR-22 y la huella que no cambia sin flujos (AC-03). */
class ValidadorFlujosTest {
    final JsonMapper json = JsonMapper.builder().build();
    final ValidadorRecorrido validador = new ValidadorRecorrido(Set.of("recordatorio_evento")::contains);

    static final DatosDeCampana GRATIS = new DatosDeCampana("Masterclass", "GRATIS", null, null, null, null, "Ana Torres",
            100, true, LocalTime.of(8, 30),
            List.of(new DatosDeCampana.Dia(LocalDate.of(2026, 11, 20), LocalTime.of(9, 0), LocalTime.of(18, 0))), false,
            true, true);

    String base(String tipo, String flujos) {
        return """
                {"tipo":"%s","inicio":"p1","pasos":[{"id":"p1","titulo":"Bienvenida","estado":"INTERES",
                "mensaje":{"texto":"Hola"},"opciones":[{"id":"o1","texto":"Gracias","accion":{"tipo":"TERMINAR"}}],
                "recordatorio":null}]%s}""".formatted(tipo, flujos == null ? "" : ",\"flujos\":" + flujos);
    }

    List<Falta> faltas(String tipo, String flujos) {
        return validador.completo(json.readTree(base(tipo, flujos)), tipo, GRATIS);
    }

    String flujo(String disparador, String pasos) {
        return "[{\"id\":\"gracias\",\"nombre\":\"Gracias\",\"activo\":false,\"disparador\":{\"tipo\":\"" + disparador
                + "\"},\"pasos\":" + pasos + "}]";
    }

    static final String TEXTO = "{\"tipo\":\"ENVIAR_TEXTO\",\"variantes\":[\"Gracias {nombre}\"]}";

    @Test
    @DisplayName("un flujo válido y completo no tiene faltas, y sin flujos nada cambia")
    void valido() {
        String cond = "{\"tipo\":\"CONDICION\",\"condicion\":\"RESPONDIO\",\"si\":[" + TEXTO
                + "],\"no\":[{\"tipo\":\"ENVIAR_PLANTILLA\",\"plantilla\":\"recordatorio_evento\"}]}";
        assertThat(faltas("GRATUITO", flujo("INSCRIPCION_CONFIRMADA",
                "[{\"tipo\":\"ESPERAR\",\"minutos\":15}," + cond + "]"))).isEmpty();
        assertThat(faltas("GRATUITO", null)).isEmpty();
    }

    @Test
    @DisplayName("flujo sin pasos, sin acciones, y más de 10 pasos contando esperas")
    void pasos() {
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[]"))).anyMatch(x -> x.campo().equals("flujos.gracias.pasos")
                && x.mensaje().contains("no tiene pasos"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"ESPERAR\",\"minutos\":20}]")))
                .anyMatch(x -> x.mensaje().contains("no envía nada"));
        String once = String.join(",", java.util.Collections.nCopies(11, TEXTO));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + once + "]")))
                .anyMatch(x -> x.mensaje().contains("11 pasos") && x.mensaje().contains("máximo es 10"));
    }

    @Test
    @DisplayName("esperas fuera de rango y total de más de 14 días")
    void esperas() {
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"ESPERAR\",\"minutos\":5}," + TEXTO + "]")))
                .anyMatch(x -> x.campo().equals("flujos.gracias.pasos.0") && x.mensaje().contains("fuera de rango"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"ESPERAR\",\"minutos\":10081}," + TEXTO + "]")))
                .anyMatch(x -> x.mensaje().contains("fuera de rango"));
        String largo = "{\"tipo\":\"ESPERAR\",\"minutos\":10080}";
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + largo + "," + largo + "," + largo + "," + TEXTO + "]")))
                .anyMatch(x -> x.mensaje().contains("más de 14 días"));
    }

    @Test
    @DisplayName("condición dentro de condición")
    void condicionDentro() {
        String interna = "{\"tipo\":\"CONDICION\",\"condicion\":\"RESPONDIO\",\"si\":[" + TEXTO + "],\"no\":[]}";
        String externa = "{\"tipo\":\"CONDICION\",\"condicion\":\"RESPONDIO\",\"si\":[" + interna + "],\"no\":[" + TEXTO + "]}";
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + externa + "]")))
                .anyMatch(x -> x.campo().equals("flujos.gracias.pasos.0.si.0") && x.mensaje().contains("dentro de otra"));
    }

    @Test
    @DisplayName("el disparador tiene que corresponder al tipo del recorrido")
    void disparador() {
        assertThat(faltas("GRATUITO", flujo("PAGO_CONFIRMADO", "[" + TEXTO + "]")))
                .anyMatch(x -> x.campo().equals("flujos.gracias.disparador") && x.mensaje().contains("de pago"));
        assertThat(faltas("PAGADO", flujo("INSCRIPCION_CONFIRMADA", "[" + TEXTO + "]")))
                .anyMatch(x -> x.campo().equals("flujos.gracias.disparador") && x.mensaje().contains("gratuita"));
    }

    @Test
    @DisplayName("plantilla no aprobada, paso que no existe, etapa inexistente y bienvenida sin cargar")
    void referencias() {
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"ENVIAR_PLANTILLA\",\"plantilla\":\"otra\"}]")))
                .anyMatch(x -> x.mensaje().contains("no está aprobada"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"ENVIAR_PASO\",\"paso\":\"nada\"}]")))
                .anyMatch(x -> x.mensaje().contains("no existe («nada»)"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"MARCAR_ETAPA\",\"etapa\":\"INEXISTENTE\"}]")))
                .anyMatch(x -> x.mensaje().contains("etapa que no existe"));
        DatosDeCampana sinBienvenida = new DatosDeCampana("M", "GRATIS", null, null, null, null, "Ana Torres", 100, true,
                null, GRATIS.dias(), false, true, false);
        assertThat(validador.completo(json.readTree(base("GRATUITO", flujo("FRASE_ENTRADA",
                "[{\"tipo\":\"ENVIAR_BIENVENIDA\"}]"))), "GRATUITO", sinBienvenida))
                .anyMatch(x -> x.mensaje().contains("no tiene bienvenida"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[{\"tipo\":\"ENVIAR_PASO\",\"paso\":\"p1\"},"
                + "{\"tipo\":\"MARCAR_ETAPA\",\"etapa\":\"INTERES\"},{\"tipo\":\"ENVIAR_BIENVENIDA\"}]"))).isEmpty();
    }

    @Test
    @DisplayName("marcadores: cerrados y con su dato; {{enlace}} pide enlace de la sesión")
    void marcadores() {
        String texto = "[{\"tipo\":\"ENVIAR_TEXTO\",\"variantes\":[\"Mira {{telefono}} y {{enlace}}\"]}]";
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", texto))).anyMatch(x -> x.mensaje().contains("{{telefono}}"));
        DatosDeCampana sinEnlace = new DatosDeCampana("M", "GRATIS", null, null, null, null, "Ana Torres", 100, true, null,
                GRATIS.dias(), false, false, true);
        assertThat(validador.completo(json.readTree(base("GRATUITO", flujo("FRASE_ENTRADA",
                "[{\"tipo\":\"ENVIAR_TEXTO\",\"variantes\":[\"Entra {{enlace}}\"]}]"))), "GRATUITO", sinEnlace))
                .anyMatch(x -> x.mensaje().contains("no tiene enlace de la sesión"));
    }

    @Test
    @DisplayName("más de cinco flujos, dos con el mismo id y claves que no existen se rechazan al guardar o publicar")
    void flujos() {
        String uno = "{\"id\":\"a\",\"nombre\":\"A\",\"activo\":false,\"disparador\":{\"tipo\":\"FRASE_ENTRADA\"},\"pasos\":["
                + TEXTO + "]}";
        assertThat(validador.forma(json.readTree(base("GRATUITO", "[" + String.join(",",
                java.util.Collections.nCopies(6, uno)) + "]")), "GRATUITO")).anyMatch(x -> x.mensaje().contains("máximo es 5"));
        assertThat(faltas("GRATUITO", "[" + uno + "," + uno + "]")).anyMatch(x -> x.mensaje().contains("repite el identificador"));
        String raro = "{\"id\":\"a\",\"nombre\":\"A\",\"extra\":1,\"disparador\":{\"tipo\":\"FRASE_ENTRADA\"},\"pasos\":[" + TEXTO + "]}";
        assertThat(validador.forma(json.readTree(base("GRATUITO", "[" + raro + "]")), "GRATUITO"))
                .anyMatch(x -> x.mensaje().contains("extra"));
    }

    @Test
    @DisplayName("AC-03: sin flujos (o con la lista vacía) la huella es la de siempre; con flujos cambia")
    void huella() {
        JsonNode sin = json.readTree(base("GRATUITO", null));
        JsonNode vacio = json.readTree(base("GRATUITO", "[]"));
        JsonNode nulo = json.readTree(base("GRATUITO", "null"));
        JsonNode con = json.readTree(base("GRATUITO", flujo("FRASE_ENTRADA", "[" + TEXTO + "]")));
        assertThat(Huella.de(vacio)).isEqualTo(Huella.de(sin));
        assertThat(Huella.de(nulo)).isEqualTo(Huella.de(sin));
        assertThat(Huella.de(con)).isNotEqualTo(Huella.de(sin));
        assertThat(((ObjectNode) sin).has("flujos")).isFalse();
    }

    @Test
    @DisplayName("spec 043, FR-10: un paso con «ab» exige exactamente 2 variantes; sin «ab» sigue válido con 1 a 3")
    void abitrage() {
        String dos = "{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":true,\"variantes\":[\"Hola {nombre}\",\"Qué tal {nombre}\"]}";
        String tres = "{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":true,\"variantes\":[\"Uno\",\"Dos\",\"Tres\"]}";
        String una = "{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":true,\"variantes\":[\"Uno\"]}";
        String sinMedir = "{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":false,\"variantes\":[\"Uno\",\"Dos\",\"Tres\"]}";
        String raro = "{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":\"si\",\"variantes\":[\"Uno\",\"Dos\"]}";
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + dos + "]"))).isEmpty();
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + sinMedir + "]"))).isEmpty();
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + tres + "]"))).anyMatch(x -> x.mensaje().contains("exactamente 2"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + una + "]"))).anyMatch(x -> x.mensaje().contains("exactamente 2"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + raro + "]"))).anyMatch(x -> x.mensaje().contains("medir A/B"));
    }

    @Test
    @DisplayName("spec 043: «ab» solo en un paso de primer nivel (el experimento se ubica por su lugar en el flujo); dentro de una rama no se publica")
    void abSoloEnPrimerNivel() {
        String dos = "{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":true,\"variantes\":[\"Hola\",\"Qué tal\"]}";
        String enRama = "{\"tipo\":\"CONDICION\",\"condicion\":\"RESPONDIO\",\"si\":[" + dos + "],\"no\":[" + TEXTO + "]}";
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + enRama + "]"))).anyMatch(x -> x.mensaje().contains("primer nivel"));
        assertThat(faltas("GRATUITO", flujo("FRASE_ENTRADA", "[" + dos + "]"))).isEmpty();
    }
}
