package com.renaser.crm.renaser_crm.difusiones.infraestructura;

import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Los objetos que la difusión guarda como texto JSON (variables, fuentes, evidencia): a texto y de vuelta. */
@Component
public class JsonDeDifusion {

    private static final TypeReference<Map<String, String>> MAPA = new TypeReference<>() { };

    private final ObjectMapper json;

    public JsonDeDifusion(ObjectMapper json) {
        this.json = json;
    }

    public String texto(Object valor) {
        return json.writeValueAsString(valor);
    }

    public Map<String, String> mapa(String texto) {
        return texto == null || texto.isBlank() ? Map.of() : json.readValue(texto, MAPA);
    }
}
