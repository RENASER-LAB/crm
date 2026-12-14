package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/** El tipo con que Meta publica algo, y el formato al que cuenta. */
public enum TipoDePublicacion {
    REEL(Formato.VIDEO), VIDEO(Formato.VIDEO), IMAGEN(Formato.FLYER), CARRUSEL(Formato.FLYER);

    private final Formato formato;

    TipoDePublicacion(Formato formato) {
        this.formato = formato;
    }

    public Formato formato() {
        return formato;
    }
}
