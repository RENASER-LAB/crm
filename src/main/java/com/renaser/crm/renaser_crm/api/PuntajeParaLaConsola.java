package com.renaser.crm.renaser_crm.api;

import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * El puntaje del coach de una conversación (spec 043, R24) como lo lee la consola. El bot lo da en su forma ({@code snake_case}, cada criterio de
 * 0 a 2, los no evaluados en {@code null}); la consola pide criterios de 10 puntos con su etiqueta, el estado y {@code camelCase}. Esa traducción
 * vive aquí, en el único lugar que habla con las dos, y no en el bot ni en la pantalla. Sin teléfono ni ids del bot.
 */
final class PuntajeParaLaConsola {

    /** Los 10 criterios de la rúbrica, en orden, con su etiqueta en la consola. */
    private static final Map<String, String> ETIQUETAS = new LinkedHashMap<>();
    private static final int PUNTOS_POR_CRITERIO = 10;
    private static final int MAXIMO_DEL_BOT = 2;

    static {
        ETIQUETAS.put("intencion", "Entiende lo que la persona busca");
        ETIQUETAS.put("respuesta_directa", "Responde lo que le preguntaron");
        ETIQUETAS.put("memoria", "Recuerda lo que ya dijo la persona");
        ETIQUETAS.put("voz", "Habla con la voz de la marca");
        ETIQUETAS.put("veracidad", "No inventa precios, cupos ni fechas");
        ETIQUETAS.put("encaje", "Ofrece lo que le conviene a la persona");
        ETIQUETAS.put("siguiente_paso", "Propone el siguiente paso");
        ETIQUETAS.put("cuidado", "Trata con cuidado los temas delicados");
        ETIQUETAS.put("permisos", "Respeta los permisos de contacto");
        ETIQUETAS.put("estado_crm", "Deja bien el estado en el CRM");
    }

    private PuntajeParaLaConsola() {
    }

    static ObjectNode de(JsonNode bot, ObjectMapper json) {
        ObjectNode c = json.createObjectNode();
        JsonNode total = bot.path("total");
        c.put("conversacionId", bot.path("conversation_id").asString(""));
        c.put("estado", total.isNumber() ? "CALIFICADA" : "SIN_CALIFICAR");
        if (total.isNumber()) c.put("total", total.asInt()); else c.putNull("total");
        c.put("veto", !bot.path("vetos").isEmpty());
        c.put("ganadora", bot.path("ganadora").asBoolean(false));
        c.put("evaluados", bot.path("evaluados").asInt(0));
        ArrayNode criterios = c.putArray("criterios");
        ETIQUETAS.forEach((clave, etiqueta) -> {
            JsonNode valor = bot.path("criterios").path(clave);
            if (!valor.isNumber()) return;
            criterios.addObject().put("clave", clave).put("etiqueta", etiqueta).put("puntos", valor.asInt() * PUNTOS_POR_CRITERIO / MAXIMO_DEL_BOT)
                    .put("max", PUNTOS_POR_CRITERIO);
        });
        JsonNode momento = bot.path("momento_clave");
        if (momento.isString()) c.put("momentoClave", momento.asString()); else c.putNull("momentoClave");
        ArrayNode mejoras = c.putArray("mejoras");
        bot.path("mejoras").forEach(m -> {
            if (m.isString()) mejoras.add(m.asString());
        });
        return c;
    }
}
