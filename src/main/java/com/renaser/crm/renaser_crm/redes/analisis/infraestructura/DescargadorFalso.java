package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.DescargadorDeImagenes;
import java.util.Optional;

/**
 * El descargador de {@code dev} y de las pruebas: un PNG de un píxel, sin salir a internet. Las portadas de los reels de
 * {@link LectorDeContenidoFalso#IG_GRANDE} «ya no están», para ver el análisis sin imagen (AC-16).
 */
public class DescargadorFalso implements DescargadorDeImagenes {

    private static final String PIXEL =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    @Override
    public Optional<ImagenDescargada> descargar(String url) {
        return url == null || esPortadaDeReel(url) ? Optional.empty() : Optional.of(new ImagenDescargada("image/png", PIXEL));
    }

    /** En la cuenta grande, una de cada tres publicaciones (g0, g3, g6…) es un reel. */
    private static boolean esPortadaDeReel(String url) {
        String marca = LectorDeContenidoFalso.IG_GRANDE + "_g";
        int i = url.indexOf(marca);
        return i >= 0 && Integer.parseInt(url.substring(i + marca.length()).replaceAll("\\D.*", "")) % 3 == 0;
    }
}
