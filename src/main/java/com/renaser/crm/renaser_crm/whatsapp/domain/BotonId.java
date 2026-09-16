package com.renaser.crm.renaser_crm.whatsapp.domain;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Los dos botones de {@code confirmacion_registro} ({@code contracts/templates.md}).
 *
 * <p><b>Se compara normalizado, no por igualdad exacta.</b> El motivo es concreto: Meta
 * <b>elimina el guion bajo</b> del texto visible de un botón de respuesta rápida. Escribes
 * {@code NO_PODRE} en el editor y guarda {@code NOPODRE}. Como el {@code payload} que llega en
 * el webhook es ese mismo texto —salvo que se mande uno explícito al enviar, cosa que no
 * hacemos—, una comparación estricta contra {@code "NO_PODRE"} <b>nunca</b> acertaría y el
 * botón no haría nada, sin error visible.
 *
 * <p>Normalizar además libera al texto visible de tener que parecer una constante: el botón
 * puede decir «No podré», con su espacio y su tilde, y seguir resolviendo al mismo id. Quien
 * recibe el mensaje lee lenguaje natural; el sistema sigue viendo {@code NO_PODRE}.
 *
 * <p>Los ids del contrato no cambian: son los de {@link #CONFIRMO} y {@link #NO_PODRE}.
 */
public final class BotonId {

    /** Id del contrato. Lo que el sistema entiende, no necesariamente lo que se lee en pantalla. */
    public static final String CONFIRMO = "CONFIRMO";
    public static final String NO_PODRE = "NO_PODRE";

    private static final Pattern MARCAS_DIACRITICAS = Pattern.compile("\\p{M}");
    private static final Pattern NO_LETRAS = Pattern.compile("[^A-Z]");

    private BotonId() {
    }

    /** {@code CONFIRMO}, {@code Confirmo}, {@code confirmo} — el mismo botón. */
    public static boolean esConfirmo(String payload) {
        return CONFIRMO.equals(normalizar(payload));
    }

    /** {@code NO_PODRE}, {@code NOPODRE}, {@code No podré}, {@code NO PODRÉ} — el mismo botón. */
    public static boolean esNoPodre(String payload) {
        return normalizar(NO_PODRE).equals(normalizar(payload));
    }

    /**
     * Mayúsculas, sin tildes y sin nada que no sea una letra.
     *
     * <p>Se descartan guiones bajos, espacios y puntuación porque son exactamente los
     * caracteres que Meta puede alterar entre lo que escribes y lo que devuelve.
     */
    static String normalizar(String payload) {
        if (payload == null) {
            return "";
        }
        String sinTildes = MARCAS_DIACRITICAS
                .matcher(Normalizer.normalize(payload, Normalizer.Form.NFD))
                .replaceAll("");
        return NO_LETRAS.matcher(sinTildes.toUpperCase()).replaceAll("");
    }
}
