package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.MensajeHilo;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Las ayudas de IA de la consola: resumir una conversación y redactar una respuesta del bot.
 *
 * <p><b>Solo lectura.</b> Nada de aquí envía a WhatsApp ni guarda: devuelve un borrador que una
 * persona lee, copia o revisa. Por eso no pasa por el {@code PolicyGate}: no hay envío que frenar.
 *
 * <p>El contexto lo arma Spring con lo que ya tiene (como en {@code /agent/invoke}: el agente no
 * consulta la base). Al modelo no va el teléfono de la persona, y los números largos que ella
 * escribió (otro teléfono, un DNI) salen tapados.
 *
 * <p>Si el agente no contesta, {@link IaNoDisponibleException}: la API responde 503 con un mensaje
 * amable y la consola sigue funcionando sin la IA.
 */
@Service
public class AsistenteIaService {

    /** Cuántos mensajes del final del hilo ve el modelo. Suficiente para el contexto, barato. */
    static final int ULTIMOS_MENSAJES = 30;

    static final String NO_DISPONIBLE =
            "La IA no está disponible en este momento. Inténtalo en un minuto; mientras, puedes hacerlo a mano.";

    /** Teléfonos, DNI, tarjetas: 7 dígitos o más, con espacios o guiones entre medio. */
    private static final Pattern NUMERO_LARGO = Pattern.compile("\\+?\\d(?:[\\s-]?\\d){6,}");

    private final ConversacionConsultaService conversaciones;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final AgentClient agente;

    public AsistenteIaService(ConversacionConsultaService conversaciones, EventoRepository eventos,
                              DiaEventoRepository dias, AgentClient agente) {
        this.conversaciones = conversaciones;
        this.eventos = eventos;
        this.dias = dias;
        this.agente = agente;
    }

    /** @throws RecursoNoEncontradoException si la conversación no existe (404) */
    public AsistenteEquipo.ResumenConversacion resumir(UUID conversacionId) {
        ConversacionDetalle d = conversaciones.detalle(conversacionId);
        List<MensajeHilo> hilo = d.mensajes().stream()
                .map(AsistenteIaService::mensaje)
                .filter(Objects::nonNull)
                .toList();
        if (hilo.stream().noneMatch(m -> "ENTRANTE".equals(m.direccion()))) {
            throw new IllegalArgumentException("Esta conversación todavía no tiene mensajes de la persona para resumir.");
        }
        List<MensajeHilo> ultimos = hilo.subList(Math.max(0, hilo.size() - ULTIMOS_MENSAJES), hilo.size());
        var persona = new AsistenteEquipo.Persona(d.nombre(), d.evento(),
                d.estadoAsistente() == null ? null : d.estadoAsistente().name());
        return agente.resumirConversacion(new AsistenteEquipo.PeticionResumen(ultimos, persona))
                .orElseThrow(() -> new IaNoDisponibleException(NO_DISPONIBLE));
    }

    /**
     * @param eventoId null: respuesta general. Si viene, el agente recibe nombre, fecha, sede y
     *                 dirección del evento; lo que no esté, lo deja como {@code [COMPLETAR …]}
     */
    public AsistenteEquipo.RespuestaRedactada redactar(String descripcion, UUID eventoId, String tono) {
        String limpia = descripcion == null ? "" : descripcion.strip();
        if (limpia.length() < 4) {
            throw new IllegalArgumentException("Describe en una línea qué debe responder el bot (ej.: el precio y cómo pagar).");
        }
        if (limpia.codePointCount(0, limpia.length()) > AsistenteEquipo.MAX_DESCRIPCION) {
            throw new IllegalArgumentException("La descripción va hasta " + AsistenteEquipo.MAX_DESCRIPCION + " caracteres.");
        }
        String t = tono == null || tono.isBlank() ? null : tono.strip();
        if (t != null && t.length() > 60) {
            t = t.substring(0, 60);
        }
        AsistenteEquipo.EventoRedaccion evento = eventoId == null ? null : evento(eventoId);
        return agente.redactarRespuestaBot(new AsistenteEquipo.PeticionRedaccion(limpia, evento, t))
                .orElseThrow(() -> new IaNoDisponibleException(NO_DISPONIBLE));
    }

    // ------------------------------------------------------------------ interno

    private AsistenteEquipo.EventoRedaccion evento(UUID id) {
        Evento e = eventos.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + id));
        List<DiaEvento> suyos = dias.findByEventoIdOrderByFechaAsc(id);
        return new AsistenteEquipo.EventoRedaccion(e.getNombre(), fechas(suyos), e.getSede(), e.getDireccion());
    }

    /** {@code 2026-10-20 09:00–18:00; 2026-10-21 09:00–13:00}, o null si no tiene días. */
    static String fechas(List<DiaEvento> dias) {
        if (dias.isEmpty()) {
            return null;
        }
        return String.join("; ", dias.stream().map(d -> d.getFecha()
                + (d.getInicio() == null ? "" : " " + hora(d.getInicio()) + (d.getFin() == null ? "" : "–" + hora(d.getFin()))))
                .toList());
    }

    private static String hora(java.time.LocalTime t) {
        return "%02d:%02d".formatted(t.getHour(), t.getMinute());
    }

    /** Lo que se le enseña al modelo de cada mensaje. Sin nada legible, se omite. */
    static MensajeHilo mensaje(ConversacionDetalle.Mensaje m) {
        String texto;
        if (m.texto() != null && !m.texto().isBlank()) {
            texto = m.texto().strip();
        } else if (m.botonId() != null && !m.botonId().isBlank()) {
            texto = "[tocó el botón " + m.botonId() + "]";
        } else if (m.plantilla() != null && !m.plantilla().isBlank()) {
            texto = "[plantilla: " + (m.etiqueta() == null ? m.plantilla() : m.etiqueta()) + "]";
        } else {
            return null;
        }
        return new MensajeHilo(m.direccion(), tapar(texto), m.creadoEn() == null ? null : m.creadoEn().toString());
    }

    static String tapar(String texto) {
        return NUMERO_LARGO.matcher(texto).replaceAll("[número]");
    }
}
