package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento.Mensaje;
import com.renaser.crm.renaser_crm.shared.ports.ConversacionDeInteresado;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * La conversación de un interesado leída del bot (spec 031, FR-005): busca la conversación por el número exacto y trae sus
 * últimos mensajes con la misma credencial de la bandeja. Solo lectura. Nunca lanza ni loguea el contenido: si el bot no
 * contesta, el Seguimiento sigue con el puntaje base.
 */
@Component
public class ConversacionDeInteresadoBot implements ConversacionDeInteresado {

    private static final Logger log = LoggerFactory.getLogger(ConversacionDeInteresadoBot.class);

    private final ObjectProvider<BandejaConversacion> bot;
    private final Clock reloj;

    public ConversacionDeInteresadoBot(ObjectProvider<BandejaConversacion> bot, Clock reloj) {
        this.bot = bot;
        this.reloj = reloj;
    }

    @Override
    public Optional<Hilo> de(String telefonoNormalizado, UUID cuentaId, int maximo) {
        BandejaConversacion b = bot.getIfAvailable();
        if (b == null || telefonoNormalizado == null) {
            return Optional.empty();
        }
        try {
            String digitos = telefonoNormalizado.replaceAll("\\D", "");
            var lista = b.conversaciones(b.cuenta(), Map.of("search", digitos, "postulantes", "excluir", "limit", "50"));
            if (!lista.ok()) {
                return Optional.empty();
            }
            for (JsonNode c : lista.cuerpo().path("items")) {
                if (!digitos.equals(c.path("interlocutor").asString(""))) {
                    continue;
                }
                UUID id = UUID.fromString(c.path("conversation_id").asString());
                boolean ventana = false;
                String hasta = c.path("window_until").asString("");
                if (!hasta.isBlank()) {
                    try {
                        ventana = Instant.parse(hasta).isAfter(reloj.instant());
                    } catch (RuntimeException e) {
                        ventana = false;
                    }
                }
                var mensajes = b.mensajes(id, null, Math.max(1, maximo));
                List<Mensaje> hilo = new ArrayList<>();
                if (mensajes.ok()) {
                    for (JsonNode m : mensajes.cuerpo().path("items")) {
                        String texto = texto(m.path("content"));
                        if (!texto.isBlank()) {
                            hilo.add(new Mensaje(m.path("direction").asString("SALIENTE"), texto));
                        }
                    }
                }
                return Optional.of(new Hilo(hilo, ventana));
            }
            return Optional.empty();
        } catch (RuntimeException e) {
            log.warn("seguimiento.conversacion_no_disponible tipo={}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** El texto de un mensaje, sin importar cómo lo guardó el bot (texto, cuerpo o botón tocado). */
    static String texto(JsonNode contenido) {
        if (contenido == null || contenido.isMissingNode() || contenido.isNull()) {
            return "";
        }
        if (contenido.isString()) {
            return contenido.asString();
        }
        for (String campo : new String[] {"text", "body", "texto"}) {
            JsonNode n = contenido.path(campo);
            if (n.isString()) {
                return n.asString();
            }
            if (n.path("body").isString()) {
                return n.path("body").asString();
            }
        }
        JsonNode interactivo = contenido.path("interactive");
        for (String campo : new String[] {"button_reply", "list_reply"}) {
            if (interactivo.path(campo).path("title").isString()) {
                return interactivo.path(campo).path("title").asString();
            }
        }
        return "";
    }
}
