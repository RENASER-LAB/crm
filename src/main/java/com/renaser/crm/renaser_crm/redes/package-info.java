/**
 * Redes sociales: lee de Meta las cuentas de Instagram del equipo y, desde la 008, las páginas de Facebook
 * que ve la clave, sin escribir nunca en ellas, y guarda en sus tablas la última copia buena y las ideas del
 * pipeline de contenido (specs/006-redes-sociales y specs/008-fichas-publicacion).
 *
 * <p><b>Solo lectura.</b> Toda llamada a Meta es un GET y pasa por un único cliente,
 * {@code infraestructura.ClienteGraphMeta}: lleva la clave en la cabecera, reintenta los límites de uso y
 * borra las claves de todo mensaje. {@code SoloLecturaMetaTest} vigila que ninguna otra clase del módulo use un
 * cliente HTTP y que ese no llame a nada que no sea GET.
 *
 * <p><b>Las claves.</b> La de Meta (la del usuario del sistema) solo vive en la configuración del servidor
 * ({@link RedesProperties}); la de cada página se pide a Meta en cada lectura y solo vive en una variable local
 * mientras dura. Ninguna de las dos llega al navegador, a una URL (salvo la del servidor en
 * {@code debug_token}, que Meta exige), a un registro, a una excepción ni a las copias de la base
 * ({@code ClavesNoSeFiltranIT}, SC-006).
 *
 * <p><b>Qué lee</b>, con dos puertos propios, reales o falsos según {@code renaser.redes.modo}:
 * <ul>
 *   <li>el lector de Instagram: las cuentas, el Resumen y el Contenido de cada cuenta (006) y la ficha de cada
 *       publicación (008, historia 1);</li>
 *   <li>el lector de Facebook (008): las páginas y sus publicaciones (historia 2), la ficha de cada una
 *       (historia 3) y el Resumen de la página (historia 4).</li>
 * </ul>
 * Lo que Meta no da lleva su motivo, nunca un 0. Todo va por {@code aplicacion.CacheRedes}: 10 minutos en
 * memoria y la última copia buena en {@code redes_copia} (lo de la 006) o en {@code redes_copia_detalle} (lo de
 * la 008) para cuando Meta falla. Una ficha o un resumen de página con alguna cifra caída no pisa una copia
 * completa.
 *
 * <p>Es otra app de Meta que la de WhatsApp, y no usa nada de {@code whatsapp}. De las campañas solo guarda el id
 * y pregunta por el puerto {@code shared.ports.EstadoDeCampanas}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Redes sociales")
package com.renaser.crm.renaser_crm.redes;
