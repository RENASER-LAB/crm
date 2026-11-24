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
import tools.jackson.databind.node.ObjectNode;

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
    private final ObjectMapper json;

    public PlantillasRecorrido(ObjectMapper json) {
        this.json = json;
        for (Tipo tipo : Tipo.values()) {
            try (InputStream in = new ClassPathResource("recorridos/" + tipo.name().toLowerCase() + ".json").getInputStream()) {
                plantillas.put(tipo, json.readTree(in));
            } catch (IOException e) {
                throw new UncheckedIOException("No se pudo leer la plantilla " + tipo, e);
            }
        }
    }

    /** Una copia con el seguimiento sugerido (apagado): quien la pide puede cambiarla sin tocar la plantilla. */
    public JsonNode de(Tipo tipo) {
        ObjectNode copia = (ObjectNode) plantillas.get(tipo).deepCopy();
        copia.set("seguimiento", seguimientoSugerido());
        return copia;
    }

    /**
     * El seguimiento inicial (spec 036, R5): apagado hasta que Kelin confirme los textos. Tres textos y dos plantillas
     * de marketing para quien todavía no se inscribió.
     */
    public JsonNode seguimientoSugerido() {
        return json.readTree("""
                {"activo":false,"pasos":[
                 {"tras_minutos":15,"tipo":"TEXTO","variantes":["{nombre}, ¿te llegaron bien los detalles? 😊","{nombre}, ¿pudiste ver la info del {{fecha}}?"]},
                 {"tras_minutos":180,"tipo":"TEXTO","variantes":["Te guardé tu lugar para el {{fecha}}. ¿Te lo confirmo?"]},
                 {"tras_minutos":1200,"tipo":"TEXTO","variantes":["{nombre}, ¿te ayudo con algo para que no te pierdas *{{evento}}*?"]},
                 {"tras_minutos":2880,"tipo":"PLANTILLA","plantilla":"invitacion_evento"},
                 {"tras_minutos":5760,"tipo":"PLANTILLA","plantilla":"ultimo_aviso_evento"}]}
                """);
    }

    /** El tipo que sugiere el acceso de la campaña: de pago → PAGADO; cualquier otro → GRATUITO. */
    public static Tipo sugerido(String acceso) {
        return "PAGO".equals(acceso) ? Tipo.PAGADO : Tipo.GRATUITO;
    }
}
