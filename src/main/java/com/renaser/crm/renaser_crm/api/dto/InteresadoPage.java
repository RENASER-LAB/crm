package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.Map;

/**
 * Los interesados con los filtros pedidos.
 *
 * @param conteos cuántos hay de cada temperatura (FRIO, TIBIO, CALIENTE) con los mismos filtros
 *                salvo la temperatura: así los contadores no se vuelven cero al elegir una
 */
public record InteresadoPage(List<InteresadoResumen> items, long total, Map<String, Long> conteos) {
}
