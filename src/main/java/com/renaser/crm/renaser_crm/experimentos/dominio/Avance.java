package com.renaser.crm.renaser_crm.experimentos.dominio;

import com.renaser.crm.renaser_crm.shared.ports.EtapaDeLaPersona;

/** «Avanzó de etapa» (spec 043, FR-13): la etapa de 48 horas después es posterior a la que tenía al recibir el mensaje. Pura. */
public final class Avance {

    private Avance() {
    }

    public static boolean avanzo(String etapaAlEnviar, String etapaA48h) {
        if (etapaAlEnviar == null || etapaA48h == null) return false;
        int antes = EtapaDeLaPersona.ORDEN.indexOf(etapaAlEnviar);
        int despues = EtapaDeLaPersona.ORDEN.indexOf(etapaA48h);
        return antes >= 0 && despues > antes;
    }
}
