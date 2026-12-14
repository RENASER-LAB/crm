package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/**
 * El interés (D-07): de cada 100 personas que vieron la publicación, cuántas la guardaron, la compartieron o la
 * comentaron. En Facebook no hay guardados: son compartidos y comentarios sobre los espectadores. Si falta cualquiera de
 * sus partes, o nadie la vio, no hay interés: nulo, nunca cero.
 */
public final class Interes {

    private Interes() {
    }

    public static Double de(Red red, Cifras c) {
        if (c.alcance() == null || c.alcance() <= 0 || c.compartidos() == null || c.comentarios() == null) return null;
        long suma = c.compartidos() + c.comentarios();
        if (red == Red.INSTAGRAM) {
            if (c.guardados() == null) return null;
            suma += c.guardados();
        }
        return Redondeo.dos(suma * 100.0 / c.alcance());
    }
}
