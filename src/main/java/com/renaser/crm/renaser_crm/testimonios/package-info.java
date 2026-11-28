/**
 * Banco de testimonios (spec 044, G7, G8): el resumen que cuenta una persona, el permiso que da (con su evidencia) y, mientras haya permiso,
 * su video privado. Nunca guarda ni expone teléfonos: la persona se identifica por la referencia de su conversación. El archivo vive en el
 * almacén y se sirve con enlace firmado de 15 minutos; al revocar el permiso el archivo se borra a los 7 días.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Testimonios")
package com.renaser.crm.renaser_crm.testimonios;
