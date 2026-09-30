package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Las columnas JSON del módulo (texto por H2). Un solo sitio que las lee y las escribe. */
@Component
public class MapeoJson {

    /**
     * A qué día del evento inscribe cada opción del selector.
     *
     * @param confirmado lo confirmó una persona; lo propuesto por el revisor llega sin confirmar
     * @param confianza  1.0 si lo dedujo el detector de fechas, la del agente si vino de la IA
     */
    public record Opcion(String etiqueta, UUID diaEventoId, boolean confirmado, Double confianza) {
    }

    private static final TypeReference<List<Opcion>> OPCIONES = new TypeReference<>() { };
    private static final TypeReference<List<String>> TEXTOS = new TypeReference<>() { };

    private final ObjectMapper json;

    public MapeoJson(ObjectMapper json) {
        this.json = json;
    }

    public List<Opcion> mapeo(String texto) {
        return texto == null || texto.isBlank() ? List.of() : json.readValue(texto, OPCIONES);
    }

    public String mapeo(List<Opcion> opciones) {
        return json.writeValueAsString(opciones);
    }

    public List<String> textos(String texto) {
        return texto == null || texto.isBlank() ? List.of() : json.readValue(texto, TEXTOS);
    }

    public String escribir(Object valor) {
        return json.writeValueAsString(valor);
    }
}
