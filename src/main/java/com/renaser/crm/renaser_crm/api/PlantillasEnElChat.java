package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas;
import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas.Texto;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo que leyó la persona cuando se le mandó una plantilla (spec 049). El bot guarda el nombre y los datos; el CRM, el texto.
 * Aquí se juntan. Si algo falta o falla, el mensaje queda como lo dio el bot: el chat nunca deja de abrir por esto.
 */
@Component
class PlantillasEnElChat {

    private static final Logger log = LoggerFactory.getLogger(PlantillasEnElChat.class);
    private static final Duration VIGENCIA = Duration.ofMinutes(5);
    private static final Pattern MARCA = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*}}");

    private final CatalogoPlantillas catalogo;
    private final NumerosWhatsApp numeros;
    private final Clock reloj;
    private final Map<UUID, Recordado> recordados = new ConcurrentHashMap<>();

    PlantillasEnElChat(CatalogoPlantillas catalogo, NumerosWhatsApp numeros, Clock reloj) {
        this.catalogo = catalogo;
        this.numeros = numeros;
        this.reloj = reloj;
    }

    private record Clave(String nombre, String idioma) { }

    private record Recordado(boolean principal, Instant hasta) { }

    /** @param cuenta la cuenta del bot de esa conversación, o {@code null} si todavía no se conoce */
    JsonNode agregar(JsonNode pagina, UUID cuenta) {
        if (pagina == null || !pagina.path("items").isArray()) return pagina;
        JsonNode copia = pagina.deepCopy();
        ponerTextos(copia.path("items"), cuenta);
        return copia;
    }

    /** Lo mismo sobre mensajes sueltos, que se modifican: el último de cada chat de la lista (spec 052). */
    void ponerTextos(Iterable<? extends JsonNode> mensajes, UUID cuenta) {
        Map<Clave, Optional<Texto>> vistas = new HashMap<>();
        for (JsonNode m : mensajes) {
            JsonNode c = m.path("content");
            if (!(m instanceof ObjectNode mensaje) || !"template".equals(c.path("type").asString(""))) continue;
            vistas.computeIfAbsent(new Clave(c.path("name").asString(""), c.path("language").asString("")), k -> buscar(k, cuenta))
                    .ifPresent(t -> {
                        ObjectNode p = mensaje.putObject("plantilla").put("texto", conDatos(t.cuerpo(), c.path("variables")));
                        t.botones().forEach(p.putArray("botones")::add);
                        p.put("cabecera", t.cabecera());
                    });
        }
    }

    /** Las plantillas que se pueden mandar, cada una con el texto que leerá la persona (sus datos quedan como {{1}}). */
    JsonNode conTexto(JsonNode plantillas, UUID cuenta) {
        if (plantillas == null || !plantillas.path("items").isArray()) return plantillas;
        JsonNode copia = plantillas.deepCopy();
        for (JsonNode n : copia.path("items")) {
            if (!(n instanceof ObjectNode plantilla)) continue;
            buscar(new Clave(n.path("name").asString(""), n.path("language").asString("")), cuenta).ifPresent(t -> {
                plantilla.put("texto", t.cuerpo()).put("cabecera", t.cabecera());
                t.botones().forEach(plantilla.putArray("botones")::add);
            });
        }
        return copia;
    }

    private Optional<Texto> buscar(Clave k, UUID cuenta) {
        try {
            List<Texto> textos = catalogo.textos(k.nombre(), k.idioma());
            if (textos.isEmpty()) return Optional.empty();
            if (cuenta == null) {
                // Sin saber el número, solo vale si no hay duda de cuál texto salió.
                return textos.stream().map(Texto::cuerpo).distinct().count() == 1 ? Optional.of(textos.getFirst()) : Optional.empty();
            }
            Optional<Texto> suyo = textos.stream().filter(t -> cuenta.equals(t.cuentaId())).findFirst();
            return suyo.isPresent() || !esPrincipal(cuenta) ? suyo : textos.stream().filter(t -> t.cuentaId() == null).findFirst();
        } catch (RuntimeException e) {
            log.warn("bandeja.plantilla_sin_texto nombre={} causa={}", k.nombre(), e.toString());
            return Optional.empty();
        }
    }

    /** El chat se refresca cada pocos segundos: la respuesta del bot, sea sí o no, se recuerda unos minutos. */
    private boolean esPrincipal(UUID cuenta) {
        Recordado r = recordados.get(cuenta);
        if (r == null || !reloj.instant().isBefore(r.hasta())) {
            r = new Recordado(numeros.esPrincipal(cuenta), reloj.instant().plus(VIGENCIA));
            recordados.put(cuenta, r);
        }
        return r.principal();
    }

    /** Una sola pasada: un dato que trae llaves no se vuelve a reemplazar. Sin dato, la marca se queda. */
    static String conDatos(String cuerpo, JsonNode variables) {
        return MARCA.matcher(cuerpo).replaceAll(r -> Matcher.quoteReplacement(variables.path(r.group(1)).asString(r.group())));
    }
}
