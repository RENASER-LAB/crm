package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasDeCuenta;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Las plantillas en la cuenta de WhatsApp de otro número (spec 032, FR-013) vistas desde el CRM: se piden al bot
 * ({@code /v1/numeros/{id}/plantillas}), que las crea y las lee en Meta con la cuenta (WABA) y el token <b>de ese número</b>.
 * El token está cifrado en el bot y nunca llega aquí: este cliente solo manda el id del número y la plantilla.
 *
 * <p>Usa la misma conexión y la misma credencial de servicio que la Bandeja y los números ({@link BandejaConversacion}).
 */
@Component
public class PlantillasDeNumeros implements PlantillasDeCuenta {

    /** Errores de dominio del bot que son «no se puede con ese número o esa plantilla» (422), no una caída. */
    private static final Set<String> RECHAZOS = Set.of("meta_rechazo", "numero_sin_waba", "token_no_usable",
            "numero_no_disponible", "peticion_invalida");

    private final BandejaConversacion bot;
    private final ObjectMapper json;

    public PlantillasDeNumeros(BandejaConversacion bot, ObjectMapper json) {
        this.bot = bot;
        this.json = json;
    }

    @Override
    public Creada crear(UUID cuentaId, Solicitud s) {
        Respuesta r = llamar(() -> bot.crearPlantillaDeNumero(cuentaId, graph(s)));
        if (!r.ok()) throw traducir(r);
        String id = r.cuerpo().path("id").isString() ? r.cuerpo().path("id").asString() : null;
        if (id == null || id.isBlank()) throw new NoDisponible("el bot respondió sin el id de la plantilla");
        String estado = r.cuerpo().path("status").isString() ? r.cuerpo().path("status").asString() : "PENDING";
        return new Creada(id, estado);
    }

    @Override
    public List<Remota> listar(UUID cuentaId) {
        Respuesta r = llamar(() -> bot.plantillasDeNumero(cuentaId));
        if (!r.ok()) throw traducir(r);
        JsonNode items = r.cuerpo().path("items");
        if (!items.isArray()) throw new NoDisponible("respuesta del bot fuera de contrato");
        List<Remota> todas = new ArrayList<>();
        for (JsonNode p : items) {
            if (!p.path("name").isString() || !p.path("language").isString()) continue;
            String cuerpo = null;
            String cabecera = null;
            List<String> botones = new ArrayList<>();
            for (JsonNode c : p.path("components")) {
                String tipo = c.path("type").isString() ? c.path("type").asString().toUpperCase() : "";
                switch (tipo) {
                    case "BODY" -> cuerpo = texto(c.path("text"));
                    case "HEADER" -> cabecera = c.path("format").isString() ? c.path("format").asString().toUpperCase() : null;
                    case "BUTTONS" -> c.path("buttons").forEach(b -> {
                        if (b.path("text").isString()) botones.add(b.path("text").asString());
                    });
                    default -> { }
                }
            }
            todas.add(new Remota(texto(p.path("id")), p.path("name").asString(), p.path("language").asString(),
                    texto(p.path("category")), texto(p.path("status")), texto(p.path("rejected_reason")), cuerpo,
                    List.copyOf(botones), cabecera));
        }
        return todas;
    }

    /** La plantilla en la forma de Graph, la misma que arma {@code GraphPlantillasMeta} para la cuenta por defecto. */
    private ObjectNode graph(Solicitud s) {
        ObjectNode n = json.createObjectNode();
        n.put("name", s.nombre()).put("language", s.idioma()).put("category", s.categoria());
        var componentes = n.putArray("components");
        ObjectNode body = componentes.addObject().put("type", "BODY").put("text", s.cuerpo());
        if (s.ejemplos() != null && !s.ejemplos().isEmpty()) {
            var fila = body.putObject("example").putArray("body_text").addArray();
            s.ejemplos().forEach(fila::add);
        }
        if (s.botones() != null && !s.botones().isEmpty()) {
            var botones = componentes.addObject().put("type", "BUTTONS").putArray("buttons");
            s.botones().forEach(b -> botones.addObject().put("type", "QUICK_REPLY").put("text", b));
        }
        return n;
    }

    private Respuesta llamar(java.util.function.Supplier<Respuesta> llamada) {
        try {
            return llamada.get();
        } catch (BandejaConversacion.NoDisponible e) {
            throw new NoDisponible("el bot no contestó (" + e.getMessage() + ")");
        } catch (CredencialRechazada e) {
            throw new NoDisponible("el bot no aceptó la credencial del CRM (" + e.status + ")");
        }
    }

    private static RuntimeException traducir(Respuesta r) {
        String codigo = r.codigo();
        String mensaje = r.cuerpo() != null && r.cuerpo().path("message").isString() ? r.cuerpo().path("message").asString()
                : "el bot respondió " + r.status();
        if (codigo != null && RECHAZOS.contains(codigo)) return new Rechazada(mensaje);
        return new NoDisponible(mensaje);
    }

    private static String texto(JsonNode n) {
        return n.isString() && !n.asString().isBlank() ? n.asString() : null;
    }
}
