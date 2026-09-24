package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.Map;

/**
 * Una página de contactos.
 *
 * @param conteos cuántos hay en cada etapa con los demás filtros puestos (sin el de etapa), para
 *                los chips
 */
public record ContactoPage(List<ContactoResumen> items, long total, Map<String, Long> conteos) {
}
