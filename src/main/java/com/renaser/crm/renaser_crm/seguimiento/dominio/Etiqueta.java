package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;

/** Las etiquetas cerradas que la IA puede ponerle a una conversación (spec 031, D-02). Cada una exige una frase real. */
public enum Etiqueta {
    QUIERE_PAGAR("Quiere pagar"),
    DUDA_PRECIO("Duda por el precio"),
    PIDE_FECHA_O_LUGAR("Pide fecha o lugar"),
    QUIERE_HABLAR_CON_PERSONA("Quiere hablar con una persona"),
    NO_PUEDE_ESA_FECHA("No puede esa fecha"),
    MOLESTO("Está molesto"),
    PIDIO_NO_CONTACTO("Pidió que no le escriban"),
    DICE_QUE_YA_PAGO("Dice que ya pagó"),
    PROBLEMA_CON_PAGO("Problema con el pago"),
    INTERES_OTRO_EVENTO("Interés en otro evento");

    private final String texto;

    Etiqueta(String texto) {
        this.texto = texto;
    }

    /** El código del contrato: {@code quiere_pagar}. */
    public String codigo() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** La etiqueta dicha para personas. */
    public String texto() {
        return texto;
    }

    public static Optional<Etiqueta> deCodigo(String codigo) {
        if (codigo == null) {
            return Optional.empty();
        }
        String limpio = Normalizer.normalize(codigo.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT);
        for (Etiqueta e : values()) {
            if (e.name().equals(limpio)) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }
}
