package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.time.Clock;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * El portero de mentira de dev y pruebas (principio VI): la salud sale sana y el simulador decide solo con
 * una coincidencia de texto, sin enviar nada. {@link #caido(boolean)} lo apaga para probar que la consola
 * sigue con lo último que el CRM guardó.
 */
public class PorteroFalso implements PorteroApi {

    private final ObjectMapper json;
    private final Clock reloj;
    private volatile boolean caido;

    public PorteroFalso(ObjectMapper json, Clock reloj) {
        this.json = json;
        this.reloj = reloj;
    }

    public void caido(boolean caido) {
        this.caido = caido;
    }

    @Override
    public JsonNode salud(String cuenta) {
        if (caido) throw new NoDisponible("El portero no responde.");
        ObjectNode n = json.createObjectNode();
        n.put("webhook_suscrito", true).put("cola", 0).put("latido_en", reloj.instant().toString());
        n.putNull("ultimo_evento_en");
        n.putNull("ultimo_error");
        n.putObject("cupo_usado").put("privada_h", 0).put("dm_h", 0).put("publica_h", 0);
        return n;
    }

    @Override
    public JsonNode simular(JsonNode cuerpo) {
        if (caido) throw new NoDisponible("El portero no responde.");
        String texto = cuerpo.path("evento").path("texto").asString("").toLowerCase();
        boolean coincide = false;
        for (JsonNode palabra : cuerpo.path("regla").path("palabras")) {
            if (texto.contains(palabra.asString("").toLowerCase())) coincide = true;
        }
        ObjectNode res = json.createObjectNode();
        var decisiones = res.putArray("decisiones");
        decisiones.addObject().put("paso", "disparador").put("resultado", coincide ? "COINCIDIO" : "NO_COINCIDIO")
                .put("motivo", coincide ? "El texto trae una de las palabras." : "El texto no trae ninguna de las palabras.");
        return res;
    }
}
