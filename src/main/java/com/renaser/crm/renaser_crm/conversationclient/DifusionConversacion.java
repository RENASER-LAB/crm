package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * El cliente de {@code POST /v1/difusion} del servicio de conversación (specs/046), con la credencial {@code channel:send}
 * y la conexión de los envíos ({@code renaser.conversacion.envios.*}). Igual que {@link InteresConversacion}: la real; en
 * {@code dev} sin conexión, una falsa que solo anota lo que se le pide; y fuera de {@code dev} sin conexión, una que
 * siempre dice «no disponible» (los envíos quedan pendientes con la misma clave).
 */
public interface DifusionConversacion extends DifusionAlBot {

    /** Cliente real. Nunca reintenta por su cuenta: quien reintenta repite la misma {@code Idempotency-Key}. */
    final class Http implements DifusionConversacion {
        private final ConversationClient cliente;
        private final ObjectMapper json;
        private final Supplier<UUID> principal;

        public Http(ConversationClient cliente, ObjectMapper json, Supplier<UUID> principal) {
            this.cliente = cliente;
            this.json = json;
            this.principal = principal;
        }

        @Override
        public InteresAlBot.Respuesta pedir(Solicitud s) {
            ConversationClient.Respuesta r;
            try {
                r = cliente.publicar("/v1/difusion", cuerpo(s), s.difusionEnvioId(), false);
            } catch (IOException e) {
                throw new NoDisponible("sin respuesta del bot (" + e.getClass().getSimpleName() + ")");
            } catch (BandejaConversacion.NoDisponible | BandejaConversacion.CredencialRechazada e) {
                throw new NoDisponible("no se pudo resolver la cuenta principal del bot");
            }
            try {
                // El bot contesta igual que en /v1/interes: 429 y 5xx reintentan, un 4xx es un rechazo con su motivo.
                return InteresConversacion.Http.interpretar(r);
            } catch (InteresAlBot.NoDisponible e) {
                throw new NoDisponible(e.getMessage());
            }
        }

        private ObjectNode cuerpo(Solicitud s) {
            ObjectNode n = json.createObjectNode();
            n.put("account_id", (s.cuentaId() != null ? s.cuentaId() : principal.get()).toString());
            n.put("interlocutor", s.interlocutor());
            if (s.nombre() != null && !s.nombre().isBlank()) {
                // Sin nombre en la lista no se manda: el respaldo («de nuevo») ya va dentro de la variable (spec 046, A-09).
                n.put("nombre", s.nombre().strip());
            }
            n.put("difusion_envio_id", s.difusionEnvioId().toString());
            if (s.categoria() != null) {
                n.put("categoria", s.categoria());
            }
            ObjectNode plantilla = n.putObject("plantilla").put("name", s.plantilla().nombre())
                    .put("language", s.plantilla().idioma());
            ObjectNode variables = plantilla.putObject("variables");
            s.plantilla().variables().forEach(variables::put);
            Consentimiento c = s.consentimiento();
            ObjectNode consentimiento = n.putObject("consentimiento").put("origen", c.origen()).put("texto", c.texto())
                    .put("version", c.version()).put("aceptado_en", c.aceptadoEn());
            ObjectNode evidencia = consentimiento.putObject("evidencia");
            c.evidencia().forEach(evidencia::put);
            return n;
        }
    }

    /**
     * Para {@code dev} y las pruebas: no envía nada, anota lo que se le pide y contesta {@code PLANTILLA} (o lo que se le
     * indique con {@link #responderCon}). Idempotente por {@code difusion_envio_id}, como el bot.
     */
    final class Falsa implements DifusionConversacion {
        private final List<Solicitud> llamadas = new CopyOnWriteArrayList<>();
        private final Map<UUID, InteresAlBot.Respuesta> respondidas = new ConcurrentHashMap<>();
        private volatile InteresAlBot.Respuesta siguiente = new InteresAlBot.Respuesta(InteresAlBot.Resultado.PLANTILLA, null, "falso");
        private volatile RuntimeException falla;

        @Override
        public InteresAlBot.Respuesta pedir(Solicitud s) {
            if (falla != null) {
                throw falla;
            }
            llamadas.add(s);
            return respondidas.computeIfAbsent(s.difusionEnvioId(), id -> siguiente);
        }

        public List<Solicitud> llamadas() {
            return List.copyOf(llamadas);
        }

        public void responderCon(InteresAlBot.Respuesta respuesta) {
            this.siguiente = respuesta;
        }

        /** Hace que el bot «no conteste» hasta que se pase {@code null}. */
        public void fallarCon(RuntimeException error) {
            this.falla = error;
        }

        /** Vuelve a contestar {@code PLANTILLA} a lo que se pida de nuevo (por ejemplo, ya pasó el horario). */
        public void limpiarRespuestas() {
            respondidas.clear();
            siguiente = new InteresAlBot.Respuesta(InteresAlBot.Resultado.PLANTILLA, null, "falso");
        }

        public void limpiar() {
            llamadas.clear();
            limpiarRespuestas();
            falla = null;
        }
    }

    /** Sin conexión con el bot fuera de {@code dev}. */
    final class Apagada implements DifusionConversacion {
        @Override
        public InteresAlBot.Respuesta pedir(Solicitud s) {
            throw new NoDisponible("sin conexión con el bot (RENASER_CONVERSACION_ENVIOS_BASE_URL)");
        }
    }

    @Configuration
    class Configuracion {
        @Bean
        DifusionConversacion difusionConversacion(Environment entorno, ObjectMapper json, Clock reloj,
                BandejaConversacion bandeja,
                @Value("${renaser.conversacion.envios.base-url:}") String baseUrl,
                @Value("${renaser.conversacion.envios.token:}") String token,
                @Value("${renaser.conversacion.envios.timeout-ms:2000}") long timeoutMs) {
            boolean conexion = baseUrl != null && !baseUrl.isBlank() && token != null && !token.isBlank();
            if (conexion) {
                return new Http(new ConversationClient(baseUrl, token, Duration.ofMillis(timeoutMs), true, json, reloj), json,
                        bandeja::cuenta);
            }
            return entorno.matchesProfiles("dev") ? new Falsa() : new Apagada();
        }
    }
}
