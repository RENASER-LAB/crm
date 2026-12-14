package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.util.Optional;

/**
 * Trae la imagen de una publicación para que la IA la vea. La descarga el CRM y no la IA (plan «IA»), con reglas duras: solo
 * HTTPS a los CDN de Meta, sin redirecciones, 10 segundos, 5 MB y bytes de JPEG, PNG o WebP. Nunca lanza: si no se puede, vacío,
 * y el análisis sigue con texto y cifras (FR-036).
 */
public interface DescargadorDeImagenes {

    Optional<ImagenDescargada> descargar(String url);

    /** @param tipo el que dicen los bytes; {@code base64} sin saltos de línea */
    record ImagenDescargada(String tipo, String base64) {
    }
}
