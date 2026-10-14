package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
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
 * La ayuda de IA de la consola: resumir una conversación ({@code /conversaciones}). Redactar
 * respuestas del bot era de la pantalla {@code /bot} del bot de Spring y se quitó con él.
 *
 * <p><b>Solo lectura.</b> Nada de aquí envía a WhatsApp ni guarda: devuelve un borrador que una
 * persona lee, copia o revisa. Por eso no pasa por el {@code PolicyGate}: no hay envío que frenar.
 *
 * <p>El contexto lo arma Spring con lo que ya tiene: el agente no consulta la base. Al modelo no va
 * el teléfono de la persona, y los números largos que ella escribió (otro teléfono, un DNI) salen
 * tapados.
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
    private final AgentClient agente;

    public AsistenteIaService(ConversacionConsultaService conversaciones, AgentClient agente) {
        this.conversaciones = conversaciones;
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

    // ------------------------------------------------------------------ interno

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
