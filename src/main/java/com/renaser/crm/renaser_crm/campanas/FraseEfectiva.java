package com.renaser.crm.renaser_crm.campanas;

/**
 * La frase de entrada efectiva de una campaña o variante (R3, spec 037): su {@code saludo_wa} si no está vacío; si no,
 * el saludo por defecto que la consola muestra y comparte (enlace y QR). Va en la raíz del módulo para que
 * {@code conversationclient} la use al publicar al bot sin tocar {@code campanas.aplicacion}.
 *
 * <p><b>Debe coincidir con {@code saludoPorDefecto(nombre)}</b> de {@code crm-ui/src/app/shared/whatsapp.ts}:
 * {@code "Hola, quiero info de " + nombre.trim()}. El {@code nombre} es siempre el de la <b>campaña</b>, también
 * para sus variantes (la consola pasa el de la campaña).
 */
public final class FraseEfectiva {

    private FraseEfectiva() {
    }

    public static String de(String saludoWa, String nombreCampana) {
        if (saludoWa != null && !saludoWa.isBlank()) {
            return saludoWa;
        }
        return "Hola, quiero info de " + (nombreCampana == null ? "" : nombreCampana.strip());
    }
}
