package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * El cliente de {@code POST /v1/interes} del servicio de conversación (specs/026), con la credencial {@code channel:send} y
 * la conexión de los envíos ({@code renaser.conversacion.envios.*}). Tres implementaciones, elegidas al arrancar como en
 * {@link BandejaConversacion}: la real; en {@code dev} sin conexión, una falsa que solo anota lo que se le pide; y fuera de
 * {@code dev} sin conexión, una que siempre dice «no disponible» (el CRM reintenta 2 horas y luego vence lo pendiente).
 */
public interface InteresConversacion extends InteresAlBot {

    /** Cliente real. Nunca reintenta por su cuenta: quien reintenta repite la misma {@code Idempotency-Key}. */
    final class Http implements InteresConversacion {
        private final ConversationClient cliente;
        private final ObjectMapper json;
        private final Supplier<UUID> principal;

        public Http(ConversationClient cliente, ObjectMapper json, Supplier<UUID> principal) {
            this.cliente = cliente;
            this.json = json;
            this.principal = principal;
        }

        @Override
        public Respuesta pedir(Solicitud s) {
            ConversationClient.Respuesta r;
            try {
                r = cliente.publicar("/v1/interes", cuerpo(s), s.interesMensajeId(), false);
            } catch (IOException e) {
                throw new NoDisponible("sin respuesta del bot (" + e.getClass().getSimpleName() + ")");
            } catch (BandejaConversacion.NoDisponible | BandejaConversacion.CredencialRechazada e) {
                // No se pudo saber cuál es la cuenta principal: tampoco hay a quién pedírselo todavía.
                throw new NoDisponible("no se pudo resolver la cuenta principal del bot");
            }
            return interpretar(r);
        }

        private ObjectNode cuerpo(Solicitud s) {
            ObjectNode n = json.createObjectNode();
            n.put("account_id", (s.cuentaId() != null ? s.cuentaId() : principal.get()).toString());
            n.put("interlocutor", s.interlocutor()).put("nombre", s.nombre());
            n.put("interes_mensaje_id", s.interesMensajeId().toString());
            ArrayNode eventos = n.putArray("eventos");
            for (EventoOfrecido e : s.eventos()) {
                eventos.addObject().put("evento_id", e.eventoId().toString()).put("campana_codigo", e.campanaCodigo())
                        .put("nombre", e.nombre()).put("dia", e.dia()).put("precio", e.precio()).put("etapa", e.etapa());
            }
            ObjectNode plantilla = n.putObject("plantilla").put("name", s.plantilla().nombre())
                    .put("language", s.plantilla().idioma());
            ObjectNode variables = plantilla.putObject("variables");
            s.plantilla().variables().forEach(variables::put);
            n.put("texto_normal", s.textoNormal());
            ConsentimientoAceptado c = s.consentimiento();
            ObjectNode consentimiento = n.putObject("consentimiento").put("version", c.version()).put("texto", c.texto())
                    .put("aceptado_en", c.aceptadoEn()).put("origen", c.origen());
            if (!c.evidencia().isEmpty()) {
                ObjectNode evidencia = consentimiento.putObject("evidencia");
                c.evidencia().forEach(evidencia::put);
            }
            return n;
        }

        /** 429 y 5xx son «reintenta»; un 4xx de dominio es un rechazo definitivo con su motivo. */
        static Respuesta interpretar(ConversationClient.Respuesta r) {
            int st = r.status();
            if (st == 429 || st >= 500 || st == 401 || st == 403 || st == 404) {
                throw new NoDisponible("el bot respondió " + st);
            }
            if (st == 409) {
                return new Respuesta(Resultado.RECHAZADO, "idempotencia_conflicto", null);
            }
            JsonNode b = r.cuerpo();
            if (st != 200 || b == null || !b.path("resultado").isString()) {
                if (st >= 400 && st < 500) {
                    return new Respuesta(Resultado.RECHAZADO, "bot_" + st, null);
                }
                throw new NoDisponible("respuesta del bot fuera de contrato");
            }
            try {
                return new Respuesta(Resultado.valueOf(b.path("resultado").asString()),
                        b.path("motivo").isString() ? b.path("motivo").asString() : null,
                        b.path("envio_id").isString() ? b.path("envio_id").asString() : null,
                        b.path("retry_after").isString() ? Instant.parse(b.path("retry_after").asString()) : null);
            } catch (IllegalArgumentException | java.time.format.DateTimeParseException e) {
                throw new NoDisponible("resultado del bot fuera de contrato");
            }
        }
    }

    /**
     * Para {@code dev}: no envía nada, anota lo que se le pide y contesta {@code PLANTILLA} (o lo que se le indique con
     * {@link #responderCon}). Idempotente por {@code interes_mensaje_id}, como el bot.
     */
    final class Falsa implements InteresConversacion {
        private final List<Solicitud> llamadas = new CopyOnWriteArrayList<>();
        private final Map<UUID, Respuesta> respondidas = new ConcurrentHashMap<>();
        private volatile Respuesta siguiente = new Respuesta(Resultado.PLANTILLA, null, "falso");
        private volatile RuntimeException falla;

        @Override
        public Respuesta pedir(Solicitud s) {
            if (falla != null) {
                throw falla;
            }
            llamadas.add(s);
            return respondidas.computeIfAbsent(s.interesMensajeId(), id -> siguiente);
        }

        public List<Solicitud> llamadas() {
            return List.copyOf(llamadas);
        }

        public void responderCon(Respuesta respuesta) {
            this.siguiente = respuesta;
        }

        /** Hace que el bot «no conteste» hasta que se pase {@code null}. */
        public void fallarCon(RuntimeException error) {
            this.falla = error;
        }

        /** Vuelve a contestar {@code PLANTILLA} a lo que se pida de nuevo (por ejemplo, ya pasó el horario). */
        public void limpiarRespuestas() {
            respondidas.clear();
            siguiente = new Respuesta(Resultado.PLANTILLA, null, "falso");
        }

        public void limpiar() {
            llamadas.clear();
            respondidas.clear();
            siguiente = new Respuesta(Resultado.PLANTILLA, null, "falso");
            falla = null;
        }
    }

    /** Sin conexión con el bot fuera de {@code dev}. */
    final class Apagada implements InteresConversacion {
        @Override
        public Respuesta pedir(Solicitud s) {
            throw new NoDisponible("sin conexión con el bot (RENASER_CONVERSACION_ENVIOS_BASE_URL)");
        }
    }

    @Configuration
    class Configuracion {
        @Bean
        InteresConversacion interesConversacion(Environment entorno, ObjectMapper json, Clock reloj,
                BandejaConversacion bandeja,
                @Value("${renaser.conversacion.envios.base-url:}") String baseUrl,
                @Value("${renaser.conversacion.envios.token:}") String token,
                @Value("${renaser.conversacion.envios.timeout-ms:2000}") long timeoutMs) {
            boolean conexion = baseUrl != null && !baseUrl.isBlank() && token != null && !token.isBlank();
            if (conexion) {
                // Igual que la bandeja: HTTPS, o HTTP solo hacia loopback (ConversationClient rechaza cualquier otro).
                return new Http(new ConversationClient(baseUrl, token, Duration.ofMillis(timeoutMs), true,
                        json, reloj), json, bandeja::cuenta);
            }
            return entorno.matchesProfiles("dev") ? new Falsa() : new Apagada();
        }
    }
}
