package com.renaser.crm.renaser_crm.recorridos;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Las dos plantillas de conversación (research R10): evento gratuito y evento de pago, como recursos del CRM
 * ({@code recorridos/gratuito.json} y {@code recorridos/pagado.json}). Los textos son de ejemplo, en español llano y con
 * marcadores: el dueño los revisa antes de la primera publicación real.
 */
@Component
public class PlantillasRecorrido {
    /** Los tipos de conversación que hay hoy; otros (programa, consultoría…) quedan para después. */
    public enum Tipo { GRATUITO, PAGADO }

    private final Map<Tipo, JsonNode> plantillas = new EnumMap<>(Tipo.class);

    public PlantillasRecorrido(ObjectMapper json) {
        for (Tipo tipo : Tipo.values()) {
            try (InputStream in = new ClassPathResource("recorridos/" + tipo.name().toLowerCase() + ".json").getInputStream()) {
                plantillas.put(tipo, json.readTree(in));
            } catch (IOException e) {
                throw new UncheckedIOException("No se pudo leer la plantilla " + tipo, e);
            }
        }
    }

    /** Una copia: quien la pide puede cambiarla sin tocar la plantilla. */
    public JsonNode de(Tipo tipo) {
        return plantillas.get(tipo).deepCopy();
    }

    /** El tipo que sugiere el acceso de la campaña: de pago → PAGADO; cualquier otro → GRATUITO. */
    public static Tipo sugerido(String acceso) {
        return "PAGO".equals(acceso) ? Tipo.PAGADO : Tipo.GRATUITO;
    }
}
