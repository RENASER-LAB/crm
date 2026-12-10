package com.renaser.crm.renaser_crm.recorridos;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** T011: esquema, reglas del flujo, marcadores cerrados y veracidad de lo escrito a mano. */
class ValidadorRecorridoTest {
    final JsonMapper json = JsonMapper.builder().build();
    final ValidadorRecorrido validador = new ValidadorRecorrido(Set.of("recordatorio_evento")::contains);

    static final DatosDeCampana GRATIS = new DatosDeCampana("Congreso Arequipa", "GRATIS", null, null, null, null,
            "Ana Torres", 100, true, LocalTime.of(8, 30),
            List.of(new DatosDeCampana.Dia(LocalDate.of(2026, 11, 20), LocalTime.of(9, 0), LocalTime.of(18, 0))));
    static final DatosDeCampana DE_PAGO = new DatosDeCampana("Congreso Cusco", "PAGO", new BigDecimal("150.00"), "PEN",
            "https://pago.ficticio.pe/x", null, null, null, true, null,
            List.of(new DatosDeCampana.Dia(LocalDate.of(2026, 11, 21), LocalTime.of(9, 0), LocalTime.of(18, 0))));

    /** Un solo paso de inicio con el texto dado; el resto, mínimo y válido. */
    JsonNode unPaso(String tipo, String texto) {
        return json.readTree("""
                {"tipo":"%s","inicio":"p1","pasos":[{"id":"p1","titulo":"Bienvenida","estado":"INTERES",
                "mensaje":{"texto":%s},"opciones":[{"id":"o1","texto":"Gracias","accion":{"tipo":"TERMINAR"}}],"recordatorio":null}]}
                """.formatted(tipo, json.writeValueAsString(texto)));
    }

    List<String> mensajes(List<Falta> faltas) {
        return faltas.stream().map(Falta::mensaje).toList();
    }

    // ------------------------------------------------------------------ forma

    @Test
    @DisplayName("una definición mínima y válida no tiene faltas")
    void valida() {
        assertThat(validador.completo(unPaso("GRATUITO", "¡Hola! Te esperamos en {{evento}} el {{fecha}}."), "GRATUITO", GRATIS)).isEmpty();
    }

    @Test
    @DisplayName("la forma rechaza lo que el esquema rechaza: campos que faltan, sobran o salen de rango")
    void forma() {
        assertThat(validador.forma(json.readTree("{}"), "GRATUITO")).isNotEmpty();
        assertThat(validador.forma(json.readTree("[]"), "GRATUITO")).isNotEmpty();
        JsonNode sobra = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","extra":1,"pasos":[{"id":"p1","titulo":"A","estado":"INTERES",
                "mensaje":{"texto":"hola"},"opciones":[],"recordatorio":null}]}""");
        assertThat(mensajes(validador.forma(sobra, "GRATUITO"))).anyMatch(m -> m.contains("extra"));
        JsonNode malId = json.readTree("""
                {"tipo":"GRATUITO","inicio":"P 1","pasos":[{"id":"P 1","titulo":"A","estado":"INTERES",
                "mensaje":{"texto":"hola"},"opciones":[]}]}""");
        assertThat(validador.forma(malId, "GRATUITO")).isNotEmpty();
        JsonNode dosMensajes = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"A","estado":"INTERES",
                "mensaje":{"texto":"hola","plantilla":"x"},"opciones":[]}]}""");
        assertThat(mensajes(validador.forma(dosMensajes, "GRATUITO"))).anyMatch(m -> m.contains("un texto o una plantilla"));
        // 13 pasos, mensaje largo y recordatorio fuera de 2–72 horas.
        StringBuilder pasos = new StringBuilder();
        for (int i = 1; i <= 13; i++) {
            pasos.append(i > 1 ? "," : "").append("{\"id\":\"p").append(i).append("\",\"titulo\":\"P\",\"estado\":\"INTERES\",")
                    .append("\"mensaje\":{\"texto\":\"hola\"},\"opciones\":[],\"recordatorio\":{\"tras_horas\":100,\"plantilla\":\"x\"}}");
        }
        List<String> m = mensajes(validador.forma(json.readTree("{\"tipo\":\"GRATUITO\",\"inicio\":\"p1\",\"pasos\":[" + pasos + "]}"), "GRATUITO"));
        assertThat(m).anyMatch(x -> x.contains("máximo es 12")).anyMatch(x -> x.contains("entre 2 y 72"));
        String largo = "a".repeat(1025);
        assertThat(mensajes(validador.forma(unPaso("GRATUITO", largo), "GRATUITO"))).anyMatch(x -> x.contains("1024"));
        // El tipo no puede cambiar el del flujo.
        assertThat(mensajes(validador.forma(unPaso("PAGADO", "hola"), "GRATUITO"))).anyMatch(x -> x.contains("no se puede cambiar"));
    }

    // ------------------------------------------------------------------ reglas

    @Test
    @DisplayName("botones: máximo 3 de 20 letras; en lista hasta 10 de 24")
    void botones() {
        String cuatro = """
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},
                "opciones":[{"id":"a","texto":"Uno","accion":{"tipo":"TERMINAR"}},{"id":"b","texto":"Dos","accion":{"tipo":"TERMINAR"}},
                {"id":"c","texto":"Tres","accion":{"tipo":"TERMINAR"}},{"id":"d","texto":"Cuatro","accion":{"tipo":"TERMINAR"}}]%s}]}""";
        assertThat(mensajes(validador.completo(json.readTree(cuatro.formatted("")), "GRATUITO", GRATIS)))
                .anyMatch(m -> m.contains("4 botones") && m.contains("solo deja 3"));
        assertThat(validador.completo(json.readTree(cuatro.formatted(",\"presentacion\":\"LISTA\"")), "GRATUITO", GRATIS)).isEmpty();

        JsonNode largo = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},
                "opciones":[{"id":"a","texto":"Quiero saber todos los detalles","accion":{"tipo":"TERMINAR"}}]}]}""");
        // 31 letras: no cabe ni en lista (24), así que lo frena la forma.
        assertThat(validador.completo(largo, "GRATUITO", GRATIS)).isNotEmpty();
        JsonNode veintiuna = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},
                "opciones":[{"id":"a","texto":"Quiero ver los detalles","accion":{"tipo":"TERMINAR"}}]}]}""");
        assertThat(mensajes(validador.completo(veintiuna, "GRATUITO", GRATIS))).anyMatch(m -> m.contains("más de 20 letras"));
    }

    @Test
    @DisplayName("todo botón apunta a un paso que existe; los pasos de hecho no son destino y todos se alcanzan")
    void destinosYAlcanzabilidad() {
        JsonNode d = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[
                {"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},"opciones":[
                  {"id":"a","texto":"A ningún lado","accion":{"tipo":"IR_A_PASO","paso":"nadie"}},
                  {"id":"b","texto":"A la llegada","accion":{"tipo":"IR_A_PASO","paso":"llegada"}}]},
                {"id":"huerfano","titulo":"Suelto","estado":"INTERES","mensaje":{"texto":"hola"},"opciones":[]},
                {"id":"llegada","titulo":"Llegada","estado":"CHECKIN","alcanza_por_hecho":true,"mensaje":{"texto":"hola"},"opciones":[]}]}""");
        List<String> m = mensajes(validador.completo(d, "GRATUITO", GRATIS));
        assertThat(m).anyMatch(x -> x.contains("paso que no existe (nadie)"));
        assertThat(m).anyMatch(x -> x.contains("\"Llegada\"") && x.contains("solo se alcanza cuando el sistema confirma"));
        assertThat(m).anyMatch(x -> x.contains("\"Suelto\"") && x.contains("no se puede alcanzar"));
        // El paso de hecho sí cuenta como alcanzable por sí mismo: no sale como huérfano.
        assertThat(m).noneMatch(x -> x.contains("\"Llegada\"") && x.contains("no se puede alcanzar"));
    }

    @Test
    @DisplayName("un paso de pago confirmado o llegada debe marcarse como alcanzado por hecho")
    void pasoDeHechoSinMarcar() {
        JsonNode d = json.readTree("""
                {"tipo":"PAGADO","inicio":"p1","pasos":[
                {"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},"opciones":[]},
                {"id":"p2","titulo":"Pagó","estado":"PAGO_CONFIRMADO","mensaje":{"texto":"gracias"},"opciones":[]}]}""");
        assertThat(mensajes(validador.completo(d, "PAGADO", DE_PAGO))).anyMatch(x -> x.contains("\"Pagó\"") && x.contains("Márcalo así"));
    }

    @Test
    @DisplayName("los estados y las acciones deben corresponder al tipo: ENLACE_PAGO solo en pagado, INSCRIBIR solo en gratuito")
    void tipoYAcciones() {
        JsonNode gratuitoConPago = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"Inicio","estado":"CHECKOUT","mensaje":{"texto":"hola"},
                "opciones":[{"id":"a","texto":"Pagar","accion":{"tipo":"ENLACE_PAGO"}}]}]}""");
        List<String> m = mensajes(validador.completo(gratuitoConPago, "GRATUITO", GRATIS));
        assertThat(m).anyMatch(x -> x.contains("estado (CHECKOUT)")).anyMatch(x -> x.contains("este evento es gratuito"));
        JsonNode pagadoQueInscribe = json.readTree("""
                {"tipo":"PAGADO","inicio":"p1","pasos":[{"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},
                "opciones":[{"id":"a","texto":"Inscribirme","accion":{"tipo":"INSCRIBIR"}}]}]}""");
        assertThat(mensajes(validador.completo(pagadoQueInscribe, "PAGADO", DE_PAGO))).anyMatch(x -> x.contains("la inscripción es pagando"));
        JsonNode sinDato = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"Inicio","estado":"INTERES","mensaje":{"texto":"hola"},
                "opciones":[{"id":"a","texto":"¿Cómo llego?","accion":{"tipo":"DATO_EVENTO","campo":"como_llegar"}},
                {"id":"b","texto":"¿Cuánto cuesta?","accion":{"tipo":"DATO_EVENTO","campo":"precio"}}]}]}""");
        assertThat(mensajes(validador.completo(sinDato, "GRATUITO", GRATIS))).anyMatch(x -> x.contains("cómo llegar") && x.contains("no lo tiene escrito"))
                .anyMatch(x -> x.contains("el precio"));
    }

    @Test
    @DisplayName("la plantilla del mensaje y la del recordatorio deben estar aprobadas")
    void plantillasAprobadas() {
        JsonNode d = json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[
                {"id":"p1","titulo":"Con plantilla","estado":"INTERES","mensaje":{"plantilla":"no_aprobada"},"opciones":[],
                 "recordatorio":{"tras_horas":24,"plantilla":"tampoco"}},
                {"id":"p2","titulo":"Aprobada","estado":"INTERES","alcanza_por_hecho":true,"mensaje":{"plantilla":"recordatorio_evento"},"opciones":[],
                 "recordatorio":{"tras_horas":24,"plantilla":"recordatorio_evento"}}]}""");
        List<String> m = mensajes(validador.completo(d, "GRATUITO", GRATIS));
        assertThat(m).anyMatch(x -> x.contains("\"no_aprobada\"") && x.contains("no está aprobada") || x.contains("\"no_aprobada\"") && x.contains("aprobada"));
        assertThat(m).anyMatch(x -> x.contains("\"tampoco\"") && x.contains("fuera de las 24 horas"));
        assertThat(m).noneMatch(x -> x.contains("\"Aprobada\""));
    }

    // ------------------------------------------------------------------ marcadores cerrados

    @Test
    @DisplayName("solo valen los marcadores de la lista cerrada; una llave suelta se avisa")
    void marcadoresCerrados() {
        List<String> m = mensajes(validador.completo(unPaso("GRATUITO", "Hola {{nombre}}, escribe a {{telefono}} o {fecha} y {{hora"), "GRATUITO", GRATIS));
        assertThat(m).anyMatch(x -> x.contains("{{nombre}}") && x.contains("no existe"));
        assertThat(m).anyMatch(x -> x.contains("{{telefono}}"));
        assertThat(m).anyMatch(x -> x.contains("llave"));
        for (String ok : ValidadorRecorrido.MARCADORES) {
            assertThat(ValidadorRecorrido.MARCADORES).contains(ok);
        }
        // {{ fecha }} con espacios también es el marcador.
        assertThat(validador.completo(unPaso("GRATUITO", "Es el {{ fecha }} a las {{hora}}."), "GRATUITO", GRATIS)).isEmpty();
    }

    @Test
    @DisplayName("un marcador sin dato en la campaña bloquea: {{precio}} en una gratuita, {{como_llegar}} sin escribir")
    void marcadorSinDato() {
        List<String> m = mensajes(validador.completo(unPaso("GRATUITO", "Cuesta {{precio}}. Llega así: {{como_llegar}}. Dirige {{quien_dirige}}."),
                "GRATUITO", GRATIS));
        assertThat(m).anyMatch(x -> x.contains("{{precio}}") && x.contains("no tiene precio"));
        assertThat(m).anyMatch(x -> x.contains("{{como_llegar}}") && x.contains("no tiene escrito cómo llegar"));
        assertThat(m).noneMatch(x -> x.contains("{{quien_dirige}}"));
        assertThat(mensajes(validador.completo(unPaso("GRATUITO", "Paga en {{enlace_pago}}"), "GRATUITO", GRATIS)))
                .anyMatch(x -> x.contains("este evento es gratuito"));
    }

    @Test
    @DisplayName("spec 039: {{enlace}} sin enlace de la sesión bloquea; con enlace pasa")
    void marcadorEnlaceDeLaSesion() {
        var sinEnlace = mensajes(validador.completo(unPaso("GRATUITO", "Entra en {{enlace}}"), "GRATUITO", GRATIS));
        assertThat(sinEnlace).anyMatch(x -> x.contains("{{enlace}}") && x.contains("no tiene enlace de la sesión"));
        DatosDeCampana conEnlace = new DatosDeCampana("Masterclass", "GRATIS", null, null, null, null, null, null,
                true, null, GRATIS.dias(), false, true);
        assertThat(validador.completo(unPaso("GRATUITO", "Entra en {{enlace}}"), "GRATUITO", conEnlace)).isEmpty();
        // {{enlace_pago}} no se confunde con {{enlace}}.
        assertThat(mensajes(validador.completo(unPaso("GRATUITO", "Paga en {{enlace_pago}}"), "GRATUITO", conEnlace)))
                .noneMatch(x -> x.contains("enlace de la sesión"));
    }

    // ------------------------------------------------------------------ veracidad

    @Test
    @DisplayName("una fecha escrita a mano que no es la de la campaña se bloquea con la fecha correcta y el marcador")
    void fechaMal() {
        List<String> m = mensajes(validador.completo(unPaso("GRATUITO", "Nos vemos el 15 de octubre en {{lugar}}."), "GRATUITO", GRATIS));
        assertThat(m).hasSize(1);
        assertThat(m.get(0)).contains("15/10").contains("la campaña es el 20 de noviembre").contains("{{fecha}}");
        // La misma fecha, escrita de tres maneras, y la correcta, pasan.
        assertThat(validador.completo(unPaso("GRATUITO", "Será el 20 de noviembre."), "GRATUITO", GRATIS)).isEmpty();
        assertThat(validador.completo(unPaso("GRATUITO", "Será el 20/11/2026."), "GRATUITO", GRATIS)).isEmpty();
        assertThat(validador.completo(unPaso("GRATUITO", "Será el 2026-11-20."), "GRATUITO", GRATIS)).isEmpty();
        assertThat(mensajes(validador.completo(unPaso("GRATUITO", "Será el 20 de noviembre de 2027."), "GRATUITO", GRATIS))).hasSize(1);
        // Si la campaña no tiene fecha, también lo dice.
        DatosDeCampana sinFecha = new DatosDeCampana("X", "GRATIS", null, null, null, null, null, null, true, null, List.of());
        assertThat(mensajes(validador.completo(unPaso("GRATUITO", "Es el 3 de mayo"), "GRATUITO", sinFecha)).get(0)).contains("todavía no tiene fecha");
    }

    @Test
    @DisplayName("las horas escritas a mano deben ser las de la campaña (inicio, fin o registro)")
    void horaMal() {
        assertThat(validador.completo(unPaso("GRATUITO", "Desde las 9:00 hasta las 18:00; registro 08:30."), "GRATUITO", GRATIS)).isEmpty();
        assertThat(validador.completo(unPaso("GRATUITO", "Empieza a las 9 am."), "GRATUITO", GRATIS)).isEmpty();
        List<String> m = mensajes(validador.completo(unPaso("GRATUITO", "Empieza a las 10:30 y termina a las 6 pm."), "GRATUITO", GRATIS));
        assertThat(m).hasSize(1);
        assertThat(m.get(0)).contains("10:30").contains("09:00 a 18:00").contains("{{hora}}");
    }

    @Test
    @DisplayName("los montos deben ser el precio de la campaña; en una gratuita no puede haber ninguno")
    void montoMal() {
        assertThat(validador.completo(unPaso("PAGADO", "Cuesta S/ 150 por persona."), "PAGADO", DE_PAGO)).isEmpty();
        assertThat(validador.completo(unPaso("PAGADO", "Cuesta 150 soles."), "PAGADO", DE_PAGO)).isEmpty();
        List<String> m = mensajes(validador.completo(unPaso("PAGADO", "Cuesta S/ 200 y con descuento S/. 99."), "PAGADO", DE_PAGO));
        assertThat(m).hasSize(2);
        assertThat(m.get(0)).contains("200").contains("150.00 PEN").contains("{{precio}}");
        List<String> gratis = mensajes(validador.completo(unPaso("GRATUITO", "Entrada de S/ 20."), "GRATUITO", GRATIS));
        assertThat(gratis).hasSize(1);
        assertThat(gratis.get(0)).contains("gratuita");
        // Montos con separadores de miles.
        assertThat(ValidadorRecorrido.montos("S/ 1,500.50 y 2.000,00 soles")).containsExactly(new BigDecimal("1500.50"), new BigDecimal("2000.00"));
    }

    @Test
    @DisplayName("los cupos escritos a mano deben ser los de la campaña")
    void cuposMal() {
        assertThat(validador.completo(unPaso("GRATUITO", "Hay 100 cupos."), "GRATUITO", GRATIS)).isEmpty();
        assertThat(mensajes(validador.completo(unPaso("GRATUITO", "Quedan 30 cupos."), "GRATUITO", GRATIS))).hasSize(1)
                .allMatch(x -> x.contains("son 100"));
        DatosDeCampana sinLimite = new DatosDeCampana("X", "GRATIS", null, null, null, null, null, null, true, null, GRATIS.dias());
        assertThat(mensajes(validador.completo(unPaso("GRATUITO", "Solo 30 vacantes."), "GRATUITO", sinLimite))).hasSize(1)
                .allMatch(x -> x.contains("no tiene cupos escritos"));
    }

    @Test
    @DisplayName("lo escrito como marcador no cuenta como cifra escrita a mano")
    void marcadoresNoSonCifras() {
        assertThat(validador.completo(unPaso("GRATUITO", "El {{fecha}} a las {{hora}}, {{precio}}"), "GRATUITO", GRATIS)).hasSize(1)
                .allMatch(f -> f.mensaje().contains("{{precio}}") && f.mensaje().contains("no tiene precio"));
    }

    // ------------------------------------------------------------------ seguimiento si no responde (spec 036, R5)

    /** El paso mínimo válido más el bloque de seguimiento dado (JSON). */
    JsonNode conSeguimiento(String seguimiento) {
        return json.readTree("""
                {"tipo":"GRATUITO","inicio":"p1","pasos":[{"id":"p1","titulo":"Bienvenida","estado":"INTERES",
                "mensaje":{"texto":"Hola"},"opciones":[{"id":"o1","texto":"Gracias","accion":{"tipo":"TERMINAR"}}],"recordatorio":null}],
                "seguimiento":%s}
                """.formatted(seguimiento));
    }

    static String texto(int minutos, String... variantes) {
        return "{\"tras_minutos\":" + minutos + ",\"tipo\":\"TEXTO\",\"variantes\":["
                + String.join(",", java.util.Arrays.stream(variantes).map(v -> "\"" + v + "\"").toList()) + "]}";
    }

    static String plantilla(int minutos, String nombre) {
        return "{\"tras_minutos\":" + minutos + ",\"tipo\":\"PLANTILLA\",\"plantilla\":\"" + nombre + "\"}";
    }

    List<Falta> seguimiento(boolean activo, String... pasos) {
        return validador.forma(conSeguimiento("{\"activo\":" + activo + ",\"pasos\":[" + String.join(",", pasos) + "]}"), "GRATUITO");
    }

    @Test
    @DisplayName("un recorrido sin seguimiento sigue siendo válido (compatibilidad hacia atrás)")
    void sinSeguimiento() {
        assertThat(validador.completo(unPaso("GRATUITO", "Hola {{evento}}"), "GRATUITO", GRATIS)).isEmpty();
        assertThat(validador.forma(conSeguimiento("null"), "GRATUITO")).isEmpty();
    }

    @Test
    @DisplayName("el seguimiento sugerido es válido, queda apagado y trae los cinco pasos acordados")
    void seguimientoSugeridoValido() {
        JsonNode sugerido = new PlantillasRecorrido(json).seguimientoSugerido();
        assertThat(sugerido.path("activo").asBoolean(true)).isFalse();
        assertThat(sugerido.path("pasos").size()).isEqualTo(5);
        assertThat(validador.forma(conSeguimiento(sugerido.toString()), "GRATUITO")).isEmpty();
    }

    @Test
    @DisplayName("seguimiento: hasta 5 pasos, tiempos crecientes entre 15 minutos y 7 días")
    void seguimientoTiempos() {
        assertThat(seguimiento(true, texto(15, "Hola {nombre}"), texto(60, "a"), texto(120, "b"), texto(240, "c"), texto(10080, "d"))).isEmpty();
        assertThat(mensajes(seguimiento(true, texto(15, "a"), texto(30, "a"), texto(60, "a"), texto(120, "a"), texto(240, "a"), texto(480, "a"))))
                .anyMatch(m -> m.contains("demasiados pasos"));
        assertThat(mensajes(seguimiento(true, texto(14, "a")))).anyMatch(m -> m.contains("15 minutos"));
        assertThat(mensajes(seguimiento(true, texto(10081, "a")))).anyMatch(m -> m.contains("7 días"));
        assertThat(mensajes(seguimiento(true, texto(60, "a"), texto(60, "b")))).anyMatch(m -> m.contains("creciendo"));
        assertThat(mensajes(seguimiento(true, texto(60, "a"), texto(30, "b")))).anyMatch(m -> m.contains("creciendo"));
        assertThat(seguimiento(false, "{\"tipo\":\"TEXTO\",\"variantes\":[\"a\"]}")).isNotEmpty();
    }

    @Test
    @DisplayName("seguimiento: el texto lleva 1 a 3 variantes de hasta 3 líneas y 600 letras; la plantilla, un nombre válido")
    void seguimientoVariantes() {
        assertThat(seguimiento(true, texto(15, "a", "b", "c"))).isEmpty();
        assertThat(seguimiento(true, texto(15))).isNotEmpty();
        assertThat(seguimiento(true, texto(15, "a", "b", "c", "d"))).isNotEmpty();
        assertThat(mensajes(seguimiento(true, texto(15, "a\\nb\\nc\\nd")))).anyMatch(m -> m.contains("3 líneas"));
        assertThat(seguimiento(true, texto(15, "a\\nb\\nc"))).isEmpty();
        assertThat(mensajes(seguimiento(true, texto(15, "x".repeat(601))))).anyMatch(m -> m.contains("600 letras"));
        assertThat(seguimiento(true, texto(15, "x".repeat(600)))).isEmpty();
        assertThat(seguimiento(true, plantilla(60, "invitacion_evento"))).isEmpty();
        assertThat(seguimiento(true, plantilla(60, "Con Mayúsculas"))).isNotEmpty();
        assertThat(seguimiento(true, "{\"tras_minutos\":60,\"tipo\":\"PLANTILLA\"}")).isNotEmpty();
        assertThat(seguimiento(true, "{\"tras_minutos\":60,\"tipo\":\"PLANTILLA\",\"plantilla\":\"ok\",\"variantes\":[\"a\"]}")).isNotEmpty();
        assertThat(seguimiento(true, "{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"variantes\":[\"a\"],\"plantilla\":\"ok\"}")).isNotEmpty();
        assertThat(seguimiento(true, "{\"tras_minutos\":60,\"tipo\":\"VOZ\"}")).isNotEmpty();
    }

    @Test
    @DisplayName("seguimiento: solo {nombre}, {{evento}}, {{fecha}} y {{hora}}")
    void seguimientoVariables() {
        assertThat(seguimiento(true, texto(15, "{nombre}, mira {{evento}} el {{fecha}} a las {{ hora }}"))).isEmpty();
        assertThat(mensajes(seguimiento(true, texto(15, "{{precio}}")))).anyMatch(m -> m.contains("variable que no existe"));
        assertThat(seguimiento(true, texto(15, "{apellido}"))).isNotEmpty();
        assertThat(seguimiento(true, texto(15, "{{nombre}}"))).isNotEmpty();
        assertThat(seguimiento(true, texto(15, "{nombre"))).isNotEmpty();
    }

    @Test
    @DisplayName("seguimiento: encendido exige plantillas aprobadas; apagado no bloquea la publicación")
    void seguimientoPlantillasAprobadas() {
        JsonNode encendido = conSeguimiento("{\"activo\":true,\"pasos\":[" + plantilla(60, "invitacion_evento") + "]}");
        assertThat(mensajes(validador.completo(encendido, "GRATUITO", GRATIS))).anyMatch(m -> m.contains("invitacion_evento"));
        JsonNode apagado = conSeguimiento("{\"activo\":false,\"pasos\":[" + plantilla(60, "invitacion_evento") + "]}");
        assertThat(validador.completo(apagado, "GRATUITO", GRATIS)).isEmpty();
        ValidadorRecorrido conAprobada = new ValidadorRecorrido(Set.of("invitacion_evento")::contains);
        assertThat(conAprobada.completo(encendido, "GRATUITO", GRATIS)).isEmpty();
    }

    @Test
    @DisplayName("seguimiento «medir A/B» (spec 043): ab:true con 2 variantes de texto se acepta; con 1 o 3, en plantilla o mal marcado se rechaza")
    void seguimientoMedirAb() {
        assertThat(seguimiento(false, "{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"ab\":true,\"variantes\":[\"Hola\",\"Qué tal\"]}")).isEmpty();
        assertThat(seguimiento(false, "{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"ab\":false,\"variantes\":[\"Hola\"]}")).isEmpty();
        assertThat(mensajes(seguimiento(false, "{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"ab\":true,\"variantes\":[\"Hola\"]}"))).anyMatch(m -> m.contains("exactamente 2"));
        assertThat(mensajes(seguimiento(false, "{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"ab\":true,\"variantes\":[\"a\",\"b\",\"c\"]}"))).anyMatch(m -> m.contains("exactamente 2"));
        assertThat(seguimiento(false, "{\"tras_minutos\":60,\"tipo\":\"PLANTILLA\",\"ab\":true,\"plantilla\":\"invitacion_evento\"}")).isNotEmpty();
        assertThat(mensajes(seguimiento(false, "{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"ab\":\"si\",\"variantes\":[\"a\",\"b\"]}"))).anyMatch(m -> m.contains("A/B"));
    }
}
