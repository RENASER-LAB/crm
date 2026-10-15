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
}
