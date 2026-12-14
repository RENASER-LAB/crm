package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/**
 * Cuánto publica una cuenta de un formato (FR-023). Un mes es de 30 días. Una cuenta que no publicó el formato en el periodo tiene
 * 0, no nulo: publicó cero veces.
 */
public record RitmoDeFormato(Formato formato, double porSemana, double porMes) {
}
