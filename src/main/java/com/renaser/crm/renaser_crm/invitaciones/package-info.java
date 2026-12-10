/**
 * Invitaciones a un evento (specs/034-invitaciones-eventos): invitar a quienes ya le escribieron al número de WhatsApp de
 * la marca y todavía no se inscribieron. Se reutiliza el camino de la spec 026 ({@code shared.ports.InteresAlBot},
 * {@code POST /v1/interes}): el CRM arma el público y encola una invitación por persona; el bot comprueba él mismo que la
 * persona escribió, aplica la baja y el calendario de contacto y decide si sale plantilla, mensaje o nada.
 *
 * <p>Capas, como {@code seguimiento}: {@code dominio} (reglas puras), {@code aplicacion} (un caso de uso por clase),
 * {@code infraestructura} (SQL) y {@code web} (rutas bajo {@code /api/admin/eventos/{id}/invitaciones}, detrás del
 * {@code basic_auth} de Caddy). Los contactos del bot llegan por {@code shared.ports.ContactosDelBot}; los datos del evento,
 * por SQL en {@code infraestructura}. La puerta para los demás es {@link com.renaser.crm.renaser_crm.invitaciones.RespuestasDeInvitacion}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Invitaciones a eventos")
package com.renaser.crm.renaser_crm.invitaciones;
