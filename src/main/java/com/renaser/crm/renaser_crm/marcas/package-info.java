/**
 * Marcas (specs/029-marcas, fase 1): el nivel que queda arriba de todo. Cada marca tiene sus cuentas conectadas de Meta
 * (páginas de Facebook, Instagram, números de WhatsApp y cuentas de anuncios). Esta fase no toca eventos, campañas ni
 * atribución: eso es la fase 2.
 *
 * <p>Las cuentas se cargan solas desde el portafolio comercial (puerto {@code shared.ports.PortafolioMeta}, real o falso
 * según {@code renaser.marcas.meta.modo}) y llegan «Sin asignar»; una que pierde permisos queda «Por reconectar» o «Sin
 * acceso» y nunca se borra. Las cuentas de Instagram y Facebook siguen en {@code red_cuenta} (se les suma la marca) y los
 * números de WhatsApp en el bot: aquí solo se guarda a qué marca pertenece cada uno ({@code cuenta_marca}). El token del
 * portafolio vive solo en la configuración del servidor: nunca en un registro, en una excepción ni en la API.
 *
 * <p>Capas: {@code dominio}, {@code aplicacion} (un caso de uso por clase), {@code infraestructura} (SQL y Graph API) y
 * {@code web} (rutas bajo {@code /api/admin/marcas} y {@code /api/admin/cuentas-meta}).
 */
@org.springframework.modulith.ApplicationModule(displayName = "Marcas y cuentas de Meta")
package com.renaser.crm.renaser_crm.marcas;
