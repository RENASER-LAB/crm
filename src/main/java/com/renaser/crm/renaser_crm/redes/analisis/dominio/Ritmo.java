package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/**
 * @param huecoMasLargoDias el mayor tiempo entre dos publicaciones seguidas del periodo; nulo con menos de dos
 * @param diasSinPublicar   desde la última publicación de la cuenta; nulo si nunca hubo
 * @param diaConMas         el día (AAAA-MM-DD) con más publicaciones; nulo si no hubo ninguna
 */
public record Ritmo(double porSemana, Integer huecoMasLargoDias, Integer diasSinPublicar, String diaConMas) {
}
