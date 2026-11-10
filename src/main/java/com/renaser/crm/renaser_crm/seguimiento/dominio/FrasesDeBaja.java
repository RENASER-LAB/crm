package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * La regla determinista (sin IA) que reconoce un «no me escriban» <b>inequívoco</b> (spec 031, decisión de Ricardo del
 * 11/11/2026): si la persona lo dijo con una de estas frases, el CRM registra la BAJA por el mecanismo de consentimiento
 * (principio II: irreversible) y el caso queda {@code BLOQUEADO}. Lo dudoso no pasa por aquí.
 *
 * <p>Se normaliza sin tildes, sin mayúsculas y sin signos, y la frase tiene que aparecer como palabras completas.
 * <b>Una frase con aplazamiento no cuenta</b>: «no me escriban más tarde, ahora estoy ocupado» pide esperar, no la baja;
 * ese caso lo puede bloquear la etiqueta de la IA {@code pidio_no_contacto}, pero sin dar de baja. {@code stop} solo vale
 * como el mensaje entero.
 */
public final class FrasesDeBaja {

    private static final List<String> FRASES = List.of("no me escriban", "no me escribas", "no me escriba",
            "ya no quiero mensajes", "no quiero mensajes", "no quiero que me escriban", "no quiero que me escribas",
            "no quiero que me escriba", "no me manden mensajes", "no me envien mensajes", "no me contacten",
            "no me contactes", "dejen de escribirme", "deja de escribirme", "dejen de mandarme mensajes",
            "borrenme", "borrame", "dame de baja", "denme de baja", "darme de baja", "me doy de baja",
            "quiero la baja", "no quiero recibir mensajes", "no quiero recibir mas mensajes");

    /** Si aparece alguna, la persona está pidiendo esperar y no la baja. */
    private static final List<String> APLAZAMIENTOS = List.of("mas tarde", "ahora no", "por ahora", "luego", "despues",
            "ahorita", "manana", "estoy ocupad", "por el momento", "otro dia");

    private FrasesDeBaja() {
    }

    /** ¿Este mensaje de la persona pide la baja sin lugar a dudas? */
    public static boolean esInequivoca(String mensaje) {
        String t = normalizar(mensaje);
        if (t.isEmpty()) {
            return false;
        }
        if (t.equals("stop") || t.equals("baja")) {
            return true;
        }
        String envuelto = " " + t + " ";
        for (String aplazamiento : APLAZAMIENTOS) {
            if (envuelto.contains(" " + aplazamiento)) {
                return false;
            }
        }
        for (String frase : FRASES) {
            if (envuelto.contains(" " + frase + " ")) {
                return true;
            }
        }
        return false;
    }

    /** ¿Alguno de los mensajes de la persona la pide? */
    public static boolean algunaEs(List<String> mensajesDeLaPersona) {
        return mensajesDeLaPersona.stream().anyMatch(FrasesDeBaja::esInequivoca);
    }

    static String normalizar(String s) {
        if (s == null) {
            return "";
        }
        String sinTildes = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        return sinTildes.replaceAll("[^a-z0-9ñ ]+", " ").replaceAll("\\s+", " ").strip();
    }
}
