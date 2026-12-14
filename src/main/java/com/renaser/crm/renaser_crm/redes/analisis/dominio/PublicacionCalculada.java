package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/**
 * Una publicación con lo que el CRM calculó de ella (nunca la IA).
 *
 * @param interes        nulo si falta alguna parte o nadie la vio
 * @param vecesLoNormal  interés ÷ mediana del interés de su formato en su cuenta; nulo si la mediana es 0 o no hay
 * @param multiploVistas solo reels: vistas ÷ mediana de vistas de los reels de su cuenta
 * @param reciente       menos de 3 días: sus cifras todavía crecen (FR-017)
 * @param pocaGente      vista por menos de 100 personas: con tan poca gente un solo guardado mueve la cifra (FR-022)
 */
public record PublicacionCalculada(Publicacion publicacion, Double interes, Double vecesLoNormal, Double multiploVistas,
                                   boolean reciente, boolean pocaGente) {

    /** Si puede salir entre las mejores o las peores. */
    public boolean valida() {
        return interes != null && !reciente && !pocaGente;
    }
}
