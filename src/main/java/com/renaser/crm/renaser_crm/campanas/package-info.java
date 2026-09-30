/**
 * Campañas: el HTML de cada landing por evento, sus versiones, la revisión contra el evento y la
 * publicación en {@code /c/{codigo}} (specs/001-campanas-landing-html).
 *
 * <p>Lee eventos y días de {@code attendee} y no escribe nada fuera de sus tablas. El registro de
 * asistentes sigue siendo de {@code intake}, que solo conoce el puerto
 * {@link com.renaser.crm.renaser_crm.shared.ports.AtribucionSink}. Hacia afuera hay dos puertos
 * propios: el almacén del HTML (S3 o disco) y el revisor con IA (agent-service o falso).
 */
@org.springframework.modulith.ApplicationModule(displayName = "Campañas")
package com.renaser.crm.renaser_crm.campanas;
