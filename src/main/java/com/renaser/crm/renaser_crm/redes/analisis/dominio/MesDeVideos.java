package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.time.YearMonth;

/** Los videos de un mes. Un mes sin videos lleva la mediana nula («sin reels»), no cero (FR-024). */
public record MesDeVideos(YearMonth mes, int reels, Double medianaVistas) {
}
