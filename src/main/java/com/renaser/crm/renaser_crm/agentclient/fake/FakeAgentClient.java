package com.renaser.crm.renaser_crm.agentclient.fake;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.BotonSugerido;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.MensajeHilo;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;

/**
 * Agente falso de la hora 0. Devuelve exactamente lo que fija
 * {@code docs/P4-agente-langgraph.md} para el primer día:
 *
 * <pre>
 *   {intencion: FUERA_DE_ALCANCE, respuesta: "", acciones: [], handoff: true, confianza: 1.0}
 * </pre>
 *
 * <p>Con esto P1 puede construir y probar todo el camino —contexto, invocación, handoff y
 * fallback— sin que el servicio Python exista todavía.
 *
 * <p>Las ayudas de la consola (resumir, redactar) devuelven un texto <b>fijo y determinista</b>
 * que dice que es de prueba, construido solo con lo que llegó: así la consola se puede usar y
 * probar en local sin clave ni modelo, y nadie confunde el resultado con uno de verdad.
 */
public class FakeAgentClient implements AgentClient {

    private static final Logger log = LoggerFactory.getLogger(FakeAgentClient.class);

    private static final List<String> RELLENO = List.of("informacion", "mas info", "detalles");

    @Override
    public Optional<AgentResult> invoke(AgentRequest request) {
        log.info("[FAKE AGENT] threadId={} -> FUERA_DE_ALCANCE handoff=true", request.threadId());
        return Optional.of(new AgentResult("FUERA_DE_ALCANCE", "", List.of(), true, 1.0d));
    }

    @Override
    public Optional<AsistenteEquipo.ResumenConversacion> resumirConversacion(AsistenteEquipo.PeticionResumen peticion) {
        List<MensajeHilo> entrantes = peticion.mensajes().stream()
                .filter(m -> "ENTRANTE".equals(m.direccion()) && m.texto() != null && !m.texto().isBlank())
                .toList();
        String ultimo = entrantes.isEmpty() ? null : entrantes.getLast().texto().strip();
        String resumen = "Resumen de prueba (IA apagada): " + peticion.mensajes().size() + " mensajes, "
                + entrantes.size() + " de la persona."
                + (ultimo == null ? "" : " Lo último que escribió: «" + cortar(ultimo, 80) + "».");
        String nombre = peticion.persona() == null || peticion.persona().nombre() == null ? ""
                : " " + peticion.persona().nombre().strip().split("\\s+")[0];
        log.info("[FAKE AGENT] resumen de {} mensajes", peticion.mensajes().size());
        return Optional.of(new AsistenteEquipo.ResumenConversacion(
                cortar(resumen, AsistenteEquipo.MAX_RESUMEN),
                ultimo != null && ultimo.contains("?") ? "DUDA" : "OTRO",
                "Lee el último mensaje y respóndele desde WhatsApp.",
                "¡Hola" + nombre + "! 😊 Gracias por escribirnos. [COMPLETAR respuesta]"));
    }

    @Override
    public Optional<AsistenteEquipo.RespuestaRedactada> redactarRespuestaBot(AsistenteEquipo.PeticionRedaccion peticion) {
        String descripcion = peticion.descripcion() == null ? "" : peticion.descripcion().strip();
        String titulo = descripcion.isEmpty() ? "Respuesta nueva"
                : cortar(Character.toUpperCase(descripcion.charAt(0)) + descripcion.substring(1), AsistenteEquipo.MAX_TITULO);
        var evento = peticion.evento();
        String texto = "¡Hola! 👋 " + (evento != null && evento.nombre() != null ? "Sobre " + evento.nombre() + ": " : "")
                + "[COMPLETAR respuesta: " + cortar(descripcion, 200) + "]"
                + (evento != null && evento.sede() != null ? "\n📍 " + evento.sede() : "");
        List<BotonSugerido> botones = new ArrayList<>();
        if (evento != null) {
            botones.add(new BotonSugerido("📍 Ubicación", "UBICACION"));
        }
        botones.add(new BotonSugerido("🙋 Hablar con alguien", "HABLAR_CON_PERSONA"));
        log.info("[FAKE AGENT] redacción de prueba");
        return Optional.of(new AsistenteEquipo.RespuestaRedactada(titulo, disparadores(descripcion),
                cortar(texto, AsistenteEquipo.MAX_TEXTO), botones));
    }

    /**
     * Sin modelo no se redacta nada: vacío, y la agenda manda su texto de respaldo (determinista,
     * con los mismos datos). Así en local se prueba el camino libre sin clave ni créditos.
     */
    @Override
    public Optional<MensajeLibre.Resultado> redactarMensaje(MensajeLibre.Peticion peticion) {
        log.info("[FAKE AGENT] redactar-mensaje {} -> sin texto (respaldo)", peticion.tipo());
        return Optional.empty();
    }

    /** Las primeras palabras largas de la descripción, en minúsculas y sin tildes; si faltan, relleno. */
    private static List<String> disparadores(String descripcion) {
        Set<String> palabras = new LinkedHashSet<>();
        String limpio = Normalizer.normalize(descripcion, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
        for (String p : limpio.split(" ")) {
            if (p.length() >= 5 && palabras.size() < AsistenteEquipo.MIN_DISPARADORES) {
                palabras.add(cortar(p, AsistenteEquipo.MAX_DISPARADOR));
            }
        }
        for (String r : RELLENO) {
            if (palabras.size() < AsistenteEquipo.MIN_DISPARADORES) {
                palabras.add(r);
            }
        }
        return List.copyOf(palabras);
    }

    /** Hasta {@code maximo} caracteres como los cuenta una persona (un emoji es uno). */
    private static String cortar(String texto, int maximo) {
        if (texto.codePointCount(0, texto.length()) <= maximo) {
            return texto;
        }
        return texto.substring(0, texto.offsetByCodePoints(0, maximo - 1)) + "…";
    }
}
