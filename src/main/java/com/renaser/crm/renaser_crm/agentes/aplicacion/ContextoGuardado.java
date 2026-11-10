package com.renaser.crm.renaser_crm.agentes.aplicacion;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Lee las cifras del JSON de un contexto guardado ({@code agente_contexto.contenido}): lo que la IA pudo citar. */
final class ContextoGuardado {

    private ContextoGuardado() {
    }

    static Map<String, BigDecimal> cifras(ObjectMapper json, String contenido) {
        Map<String, BigDecimal> cifras = new LinkedHashMap<>();
        leer(json.readTree(contenido).path("cifras"), cifras);
        return cifras;
    }

    /** Las cifras y las filas del desglose: todos los números que un texto puede citar. */
    static List<BigDecimal> numeros(ObjectMapper json, String contenido) {
        JsonNode raiz = json.readTree(contenido);
        Map<String, BigDecimal> todos = new LinkedHashMap<>();
        leer(raiz.path("cifras"), todos);
        List<BigDecimal> numeros = new ArrayList<>(todos.values());
        for (JsonNode fila : raiz.path("desglose")) {
            Map<String, BigDecimal> f = new LinkedHashMap<>();
            leer(fila.path("cifras"), f);
            numeros.addAll(f.values());
        }
        return numeros;
    }

    private static void leer(JsonNode nodo, Map<String, BigDecimal> destino) {
        for (Map.Entry<String, JsonNode> e : nodo.properties()) {
            if (e.getValue().isNumber()) {
                destino.put(e.getKey(), e.getValue().decimalValue());
            }
        }
    }
}
