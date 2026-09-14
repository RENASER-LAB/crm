/**
 * Puertos entre módulos. Fuente de verdad: {@code docs/13-plan-integracion.md} §2.4.
 *
 * <p>Materializados por P1 en la hora 0 porque la carpeta estaba vacía. Son interfaces y
 * value objects: <b>ninguna implementación de negocio de P2 vive aquí</b>.
 *
 * <p>Tres puertos están marcados {@code PROPUESTA P1}: no existen en {@code contracts/} y
 * cubren huecos reales detectados al implementar el canal. Requieren el visto bueno de P2
 * antes de considerarse congelados. Ver {@code docs/P1-implementacion.md}.
 */
@org.springframework.modulith.NamedInterface("ports")
package com.renaser.crm.renaser_crm.shared.ports;
