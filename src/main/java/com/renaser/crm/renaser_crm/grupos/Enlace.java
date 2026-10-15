package com.renaser.crm.renaser_crm.grupos;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * El enlace de invitación de un grupo de WhatsApp. Se acepta con o sin {@code www}, con {@code http}, con
 * parámetros de seguimiento ({@code ?mode=ems_copy_t}) o ancla, y se guarda siempre como
 * {@code https://chat.whatsapp.com/<código>}. Cualquier otro dominio (wa.me, canales) se rechaza.
 */
public final class Enlace {

    private static final Pattern INVITACION = Pattern.compile(
            "^(?:https?://)?(?:www\\.)?chat\\.whatsapp\\.com/([A-Za-z0-9_-]{16,32})(?:[/?#].*)?$",
            Pattern.CASE_INSENSITIVE);

    private Enlace() {
    }

    /** {@code https://chat.whatsapp.com/<código>}, o vacío si no es un enlace de invitación a un grupo. */
    public static Optional<String> normalizar(String texto) {
        if (texto == null) return Optional.empty();
        Matcher m = INVITACION.matcher(texto.strip());
        if (!m.matches()) return Optional.empty();
        return Optional.of("https://chat.whatsapp.com/" + m.group(1));
    }
}
