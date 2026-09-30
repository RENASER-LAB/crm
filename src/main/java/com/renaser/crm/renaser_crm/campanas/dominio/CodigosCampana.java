package com.renaser.crm.renaser_crm.campanas.dominio;

import org.springframework.stereotype.Component;

/**
 * Un código nuevo, libre en campañas <b>y</b> en variantes: comparten el espacio de
 * {@code (c:<codigo>)}, así que un código nunca señala a dos cosas.
 */
@Component
public class CodigosCampana {

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;

    public CodigosCampana(CampanaRepository campanas, VarianteRepository variantes) {
        this.campanas = campanas;
        this.variantes = variantes;
    }

    public String nuevo() {
        return CodigoPublico.nuevo(c -> campanas.existsByCodigo(c) || variantes.existsByCodigo(c));
    }
}
