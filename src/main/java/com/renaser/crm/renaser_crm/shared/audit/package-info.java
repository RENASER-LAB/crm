/**
 * Superficie publica del modulo {@code shared}: la usan varios modulos a la vez.
 *
 * <p>{@code @NamedInterface} la expone explicitamente. Sin ella, Spring Modulith la trataria
 * como interna y {@code EstructuraModulithTest} rechazaria cualquier uso desde fuera.
 */
@org.springframework.modulith.NamedInterface("audit")
package com.renaser.crm.renaser_crm.shared.audit;
