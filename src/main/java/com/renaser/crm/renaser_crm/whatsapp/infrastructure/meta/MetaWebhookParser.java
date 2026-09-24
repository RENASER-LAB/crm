package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.shared.events.EstadoEntrega;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;

/**
 * Traduce el payload de Meta a {@code EntradaWebhook}. Sin efectos: no persiste, no publica.
 *
 * <p>Una entrada que no se entiende se descarta con log, no revienta el lote: un mensaje de
 * tipo {@code audio} no puede tumbar la recepción de los otros cuatro del mismo webhook.
 */
@Component
public class MetaWebhookParser {

    private static final Logger log = LoggerFactory.getLogger(MetaWebhookParser.class);
    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public MetaWebhookParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public EntradaWebhook.Lote parsear(MetaWebhookPayload payload) {
        if (payload == null || payload.entry() == null) {
            return EntradaWebhook.Lote.vacio();
        }
        List<EntradaWebhook> entradas = new ArrayList<>();
        for (MetaWebhookPayload.Entry entry : payload.entry()) {
            if (entry == null || entry.changes() == null) {
                continue;
            }
            for (MetaWebhookPayload.Change change : entry.changes()) {
                if (change == null || change.value() == null) {
                    continue;
                }
                agregarMensajes(change.value(), entradas);
                agregarEstados(change.value(), entradas);
            }
        }
        return new EntradaWebhook.Lote(List.copyOf(entradas));
    }

    private void agregarMensajes(MetaWebhookPayload.Value value, List<EntradaWebhook> destino) {
        if (value.messages() == null) {
            return;
        }
        for (MetaWebhookPayload.Message m : value.messages()) {
            if (m == null || m.id() == null || m.from() == null) {
                continue;
            }
            Optional<EntradaWebhook.Mensaje> mensaje = aMensaje(m);
            if (mensaje.isPresent()) {
                destino.add(mensaje.get());
            } else {
                log.info("whatsapp.inbound.ignorado tipo={} motivo=sin_contenido_util", m.type());
            }
        }
    }

    private void agregarEstados(MetaWebhookPayload.Value value, List<EntradaWebhook> destino) {
        if (value.statuses() == null) {
            return;
        }
        for (MetaWebhookPayload.Status s : value.statuses()) {
            if (s == null || s.id() == null || s.status() == null) {
                continue;
            }
            EstadoEntrega estado;
            try {
                estado = EstadoEntrega.valueOf(s.status().toUpperCase());
            } catch (IllegalArgumentException e) {
                log.info("whatsapp.inbound.estado_desconocido valor={}", s.status());
                continue;
            }
            destino.add(new EntradaWebhook.Estado(
                    s.id(),
                    estado,
                    Telefono.normalizar(s.recipientId()),
                    instante(s.timestamp()),
                    resumenError(s.errors())));
        }
    }

    private Optional<EntradaWebhook.Mensaje> aMensaje(MetaWebhookPayload.Message m) {
        String telefono = Telefono.normalizar(m.from());
        Instant cuando = instante(m.timestamp());
        String respondeA = m.context() == null ? null : m.context().id();

        MetaWebhookPayload.Reply opcion = opcionTocada(m);
        if (opcion != null) {
            // El título va en `texto`: es lo que la persona vio y tocó, y lo que la consola enseña
            // en vez de un id que nadie escribió para ser leído.
            return Optional.of(new EntradaWebhook.Mensaje(m.id(), telefono, cuando,
                    TipoMensaje.BOTON, vacioANulo(opcion.title()), opcion.id(), null, null, respondeA));
        }

        String botonId = idDeBotonDePlantilla(m);
        if (botonId != null) {
            return Optional.of(new EntradaWebhook.Mensaje(m.id(), telefono, cuando,
                    TipoMensaje.BOTON, null, botonId, null, null, respondeA));
        }

        MetaWebhookPayload.NfmReply nfm = m.interactive() == null ? null : m.interactive().nfmReply();
        if (nfm != null) {
            Map<String, Object> datos = datosDeFlow(nfm);
            return Optional.of(new EntradaWebhook.Mensaje(m.id(), telefono, cuando,
                    TipoMensaje.FLOW, null, null, flowId(nfm, datos), datos, respondeA));
        }

        if (m.text() != null && m.text().body() != null && !m.text().body().isBlank()) {
            return Optional.of(new EntradaWebhook.Mensaje(m.id(), telefono, cuando,
                    TipoMensaje.TEXTO, m.text().body(), null, null, null, respondeA));
        }

        return Optional.empty();
    }

    /**
     * Una opción de un mensaje interactivo nuestro: un botón ({@code interactive.button_reply}) o
     * una fila de lista ({@code interactive.list_reply}). Para el sistema son lo mismo —la persona
     * eligió una opción de un menú— y los dos llegan como {@code BOTON} con el {@code id} que
     * pusimos al enviar. Antes la fila de lista se leía y se tiraba como «sin contenido útil».
     */
    private static MetaWebhookPayload.Reply opcionTocada(MetaWebhookPayload.Message m) {
        if (m.interactive() == null) {
            return null;
        }
        MetaWebhookPayload.Reply boton = m.interactive().buttonReply();
        if (boton != null && boton.id() != null) {
            return boton;
        }
        MetaWebhookPayload.Reply fila = m.interactive().listReply();
        if (fila != null && fila.id() != null) {
            return fila;
        }
        return null;
    }

    /**
     * La respuesta rápida de una PLANTILLA, que es el caso de {@code confirmacion_registro}: llega
     * como {@code button.payload}, o sólo con {@code button.text} si no se mandó payload.
     */
    private static String idDeBotonDePlantilla(MetaWebhookPayload.Message m) {
        if (m.button() != null) {
            return m.button().payload() != null ? m.button().payload() : m.button().text();
        }
        return null;
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto;
    }

    private Map<String, Object> datosDeFlow(MetaWebhookPayload.NfmReply nfm) {
        Map<String, Object> crudo = respuestaJson(nfm);
        if (crudo.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> limpio = new LinkedHashMap<>(crudo);
        limpio.remove("flow_token");
        return Map.copyOf(limpio);
    }

    private Map<String, Object> respuestaJson(MetaWebhookPayload.NfmReply nfm) {
        if (nfm.responseJson() == null || nfm.responseJson().isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(nfm.responseJson(), MAPA);
        } catch (JacksonException e) {
            log.warn("whatsapp.inbound.flow_json_invalido motivo={}", e.getOriginalMessage());
            return Map.of();
        }
    }

    /**
     * El nombre del Flow no viaja de forma fiable en {@code nfm_reply}. Convención propia: al
     * enviar se pone {@code flow_token = "<nombreFlow>:<asistenteId>"} y vuelve dentro del
     * {@code response_json}. Si falta, se deduce por la forma de los datos.
     */
    private String flowId(MetaWebhookPayload.NfmReply nfm, Map<String, Object> datos) {
        Object token = respuestaJson(nfm).get("flow_token");
        if (token instanceof String s && s.contains(":")) {
            return s.substring(0, s.indexOf(':'));
        }
        if (datos.containsKey("dias")) {
            return "seleccion_dias";
        }
        if (datos.containsKey("calificacion")) {
            return "feedback_evento";
        }
        return nfm.name() != null ? nfm.name() : "desconocido";
    }

    private static String resumenError(List<MetaWebhookPayload.Error> errores) {
        if (errores == null || errores.isEmpty()) {
            return null;
        }
        MetaWebhookPayload.Error e = errores.get(0);
        return "%s %s".formatted(e.code(), e.title() == null ? e.message() : e.title());
    }

    /** Meta manda epoch en segundos, como texto. Un timestamp ilegible no descarta la entrada. */
    private static Instant instante(String epochSegundos) {
        if (epochSegundos == null || epochSegundos.isBlank()) {
            return Instant.now();
        }
        try {
            return Instant.ofEpochSecond(Long.parseLong(epochSegundos.trim()));
        } catch (NumberFormatException e) {
            return Instant.now();
        }
    }
}
