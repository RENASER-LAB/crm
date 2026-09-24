package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;

/**
 * Lo que dejó «Crear flujos sugeridos»: respuestas nuevas, todas borrador y apagadas.
 *
 * @param origen   {@code IA} si la IA redactó los textos; {@code PLANTILLA} si no contestó
 * @param omitidos por qué faltó algún flujo (ya existía, sus palabras ya se usan)
 */
public record FlujosSugeridosDto(List<RespuestaBotDto> creadas, List<String> omitidos, String origen) {
}
