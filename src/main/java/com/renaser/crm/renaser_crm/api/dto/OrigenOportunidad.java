package com.renaser.crm.renaser_crm.api.dto;

import java.util.UUID;

/**
 * De dónde llegó una persona a un evento (R1, spec 037): la campaña y la variante, el código de
 * esa variante o campaña y, si vino de un anuncio, cuál.
 *
 * @param fuente    {@code ATRIBUCION} (su inscripción quedó atribuida) o {@code INTERESADO} (escribió
 *                  con el enlace de una campaña y aún no se inscribe)
 * @param codigo    el código interno de la variante, o el de la campaña si no hay variante
 * @param anuncio   {@code utm_content} (o, si falta, {@code utm_campaign}) del enlace; {@code null}
 *                  si no vino de un anuncio
 */
public record OrigenOportunidad(String fuente, UUID campanaId, String campana, UUID varianteId, String variante,
                                String codigo, String anuncio) {
}
