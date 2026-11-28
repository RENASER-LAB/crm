package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Las capturas de pago del bot para el CRM (spec 042, R22, FR-26 a FR-28): lee y resuelve por la misma conexión de servicio que la bandeja
 * ({@link BandejaConversacion}). El bot solo registra lo que el CRM le dice; aquí no se guarda nada ni se decide nada.
 */
@Component
public class CapturasConversacion implements CapturasDelBot {

    private final BandejaConversacion bot;
    private final ObjectMapper json;

    public CapturasConversacion(BandejaConversacion bot, ObjectMapper json) {
        this.bot = bot;
        this.json = json;
    }

    @Override
    public List<Captura> pendientes() {
        Respuesta r = alBot(bot::capturasPendientes);
        List<Captura> capturas = new ArrayList<>();
        if (!r.ok()) {
            throw noDisponible();
        }
        r.cuerpo().path("items").forEach(item -> leer(item).ifPresent(capturas::add));
        return capturas;
    }

    @Override
    public Optional<Captura> obtener(UUID id) {
        Respuesta r = alBot(() -> bot.captura(id));
        if (r.ok()) {
            return leer(r.cuerpo());
        }
        // Solo «no existe» es vacío; un 5xx o un permiso rechazado no se disfraza de captura inexistente.
        if (r.status() == 404) {
            return Optional.empty();
        }
        throw noDisponible();
    }

    @Override
    public Optional<Archivo> archivo(UUID id) {
        BandejaConversacion.Archivo a = alBot(() -> bot.archivoDeCaptura(id));
        return a == null ? Optional.empty() : Optional.of(new Archivo(a.bytes(), a.tipo()));
    }

    @Override
    public void resolver(UUID id, Estado estado, String por, String nota, String clave) {
        var cuerpo = json.createObjectNode().put("estado", estado.name()).put("por", por);
        if (nota != null) cuerpo.put("nota", nota);
        Respuesta r = alBot(() -> bot.resolverCaptura(id, cuerpo, clave));
        if (!r.ok()) {
            throw noDisponible();
        }
    }

    /** Lo que la consola entiende: sin respuesta o con la credencial rechazada es {@code 503 bandeja_no_disponible}; nunca 401 (cerraría la sesión). */
    private static <T> T alBot(Supplier<T> llamada) {
        try {
            return llamada.get();
        } catch (BandejaConversacion.NoDisponible | BandejaConversacion.CredencialRechazada e) {
            throw noDisponible();
        }
    }

    private static RechazoConCodigoException noDisponible() {
        return new RechazoConCodigoException(503, "bandeja_no_disponible", "No hay conexión con el bot: inténtalo en un momento.");
    }

    /** Una captura del bot; la que viene mal formada se ignora en vez de tumbar la lista. */
    private static Optional<Captura> leer(JsonNode n) {
        try {
            String campana = n.path("campana_id").asString("");
            return Optional.of(new Captura(UUID.fromString(n.path("id").asString("")), UUID.fromString(n.path("registro_id").asString("")),
                    campana.isBlank() ? null : UUID.fromString(campana), Estado.valueOf(n.path("estado").asString("")),
                    Instant.parse(n.path("creada_en").asString("")), n.path("con_imagen").asBoolean(false)));
        } catch (RuntimeException malFormada) {
            return Optional.empty();
        }
    }
}
