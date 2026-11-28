/**
 * Agente conversacional con IA por marca (spec 041, R10 y R14): las instrucciones del agente con sus versiones (para volver atrás), los
 * documentos del segundo cerebro, lo que el agente va aprendiendo de cada persona ({@code lead_calificacion}) y las rutas que el bot usa para
 * sus herramientas. El agente vive en el bot; aquí solo está lo que el CRM decide y recuerda. El bot recibe las instrucciones vigentes y los
 * documentos en el feed ({@code marca:<id>} y {@code doc:<id>}).
 *
 * <p>Solo agrega y queda <b>apagado</b>: una marca sin versión de instrucciones no tiene agente y publica exactamente lo de antes. No hay ningún
 * texto de marca en el código: las instrucciones y los textos nacen vacíos y los escribe el equipo. Necesita de {@code marcas} únicamente el
 * puerto {@code ConsultaDeMarcas}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Agente con IA")
package com.renaser.crm.renaser_crm.agente;
