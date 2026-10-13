package com.renaser.crm.renaser_crm.redes.infraestructura;

import com.renaser.crm.renaser_crm.redes.aplicacion.AutorizacionTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorTiktok;

/**
 * Las dos caras del mismo TikTok (specs/007, research R5): quien da los permisos y quien lee con ellos
 * son siempre el mismo objeto, real ({@code TiktokApi}), falso ({@link TiktokFalso}) o sin app
 * ({@link TiktokSinApp}). Así {@link TiktokConfig} elige una sola vez y no puede mezclar un canje falso
 * con una lectura real.
 */
public interface ImplementacionTiktok extends AutorizacionTiktok, LectorTiktok {
}
