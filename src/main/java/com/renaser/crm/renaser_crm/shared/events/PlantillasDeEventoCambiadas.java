package com.renaser.crm.renaser_crm.shared.events;

import java.util.Map;
import java.util.UUID;

/**
 * Publica P2 {@code attendee} al elegir otra plantilla para algún paso del flujo de un evento ·
 * Escucha P1 {@code scheduling}: lo pendiente con la plantilla de antes pasa a la nueva, porque
 * el ejecutor reconoce cada paso por el nombre de su plantilla y uno viejo ya no le diría nada.
 *
 * @param renombres plantilla de antes → plantilla nueva, uno por paso cambiado
 */
public record PlantillasDeEventoCambiadas(UUID eventoId, String eventoSlug, Map<String, String> renombres) {
}
