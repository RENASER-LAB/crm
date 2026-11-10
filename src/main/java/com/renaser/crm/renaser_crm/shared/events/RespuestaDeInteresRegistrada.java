package com.renaser.crm.renaser_crm.shared.events;

/**
 * La persona contestó al mensaje de interés (SÍ o «ahora no») y el CRM lo anotó (specs/026). Lo escucha el Seguimiento
 * (specs/031) para recalcular el puntaje de esa persona al instante. Lleva el teléfono porque el puntaje se calcula por
 * persona; quien lo escuche no debe loguearlo.
 *
 * @param telefonoNormalizado E.164 con «+»
 */
public record RespuestaDeInteresRegistrada(String telefonoNormalizado) {
}
