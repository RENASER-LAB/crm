package com.renaser.crm.renaser_crm.agentclient.fake;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.MensajeHilo;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;

/**
 * Agente falso para local y pruebas ({@code renaser.agente.modo=fake}).
 *
 * <p>El resumen de la consola devuelve un texto <b>fijo y determinista</b>
 * que dice que es de prueba, construido solo con lo que llegó: así la consola se puede usar y
 * probar en local sin clave ni modelo, y nadie confunde el resultado con uno de verdad. Los
 * recordatorios como texto libre devuelven vacío, y la agenda manda su texto de respaldo.
 */
public class FakeAgentClient implements AgentClient {

    private static final Logger log = LoggerFactory.getLogger(FakeAgentClient.class);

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

    /**
     * Sin modelo no se redacta nada: vacío, y la agenda manda su texto de respaldo (determinista,
     * con los mismos datos). Así en local se prueba el camino libre sin clave ni créditos.
     */
    @Override
    public Optional<MensajeLibre.Resultado> redactarMensaje(MensajeLibre.Peticion peticion) {
        log.info("[FAKE AGENT] redactar-mensaje {} -> sin texto (respaldo)", peticion.tipo());
        return Optional.empty();
    }

    /** Hasta {@code maximo} caracteres como los cuenta una persona (un emoji es uno). */
    private static String cortar(String texto, int maximo) {
        if (texto.codePointCount(0, texto.length()) <= maximo) {
            return texto;
        }
        return texto.substring(0, texto.offsetByCodePoints(0, maximo - 1)) + "…";
    }
}
