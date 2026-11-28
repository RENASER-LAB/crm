package com.renaser.crm.renaser_crm.coach.dominio;

import java.math.BigDecimal;

/**
 * Un cambio exacto que propone el informe, tal como llega del modelo (spec 043, FR-19): nada está garantizado hasta que lo revisa el
 * {@link ValidadorDeCambios}. {@code objetivo} es el documento (id) o el experimento (id) al que apunta; nulo si crea un documento o cambia
 * las instrucciones. {@code antes} es el texto que hoy rige.
 */
public record CambioPropuesto(String tipo, String objetivo, String titulo, String antes, String despues, String datoCifra, BigDecimal datoValor,
                              String resultadoEsperado) {
}
