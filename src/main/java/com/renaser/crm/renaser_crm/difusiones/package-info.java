/**
 * Difusión con plantilla (specs/Draft/046-difusion-con-plantilla): importar una lista de números (Excel o CSV) con su
 * «acepto», armar el público con esa lista y los inscritos de eventos anteriores, y mandarles por tandas una plantilla
 * aprobada por Meta. El CRM arma el público y encola un envío por persona; el bot ({@code POST /v1/difusion}) comprueba la
 * baja y el calendario de contacto, guarda la evidencia del permiso y decide si sale.
 *
 * <p>Capas, como {@code invitaciones}: {@code dominio} (reglas puras), {@code aplicacion} (un caso de uso por clase),
 * {@code infraestructura} (SQL, lector de Excel) y {@code web} (rutas bajo {@code /api/admin/difusiones}, detrás del
 * {@code basic_auth} de Caddy y apagadas sin {@code RENASER_DIFUSIONES_HABILITADO}).
 */
@org.springframework.modulith.ApplicationModule(displayName = "Difusión con plantilla")
package com.renaser.crm.renaser_crm.difusiones;
