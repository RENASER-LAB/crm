package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/**
 * Lo que Meta dio de una publicación. {@code null} es «Meta no lo dio»: nunca se vuelve 0 (FR-012).
 *
 * @param alcance        personas alcanzadas en Instagram; espectadores en Facebook
 * @param reacciones     solo Facebook
 * @param segundosVistos solo reels: lo que se ve de media
 * @param salida3s       solo reels: porcentaje (0 a 100) que sale antes de los 3 segundos
 */
public record Cifras(Long alcance, Long vistas, Long guardados, Long compartidos, Long comentarios, Long reacciones,
                     Double segundosVistos, Double salida3s) {

    public static Cifras vacias() {
        return new Cifras(null, null, null, null, null, null, null, null);
    }
}
