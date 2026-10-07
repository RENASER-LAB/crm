package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos;

/** Con {@code renaser.campanas.flyers.fondos-ia=false}, lo de siempre: no se llama a nadie (FR-022). */
public class GeneradorFondosApagado implements GeneradorFondos {

    static final String MOTIVO = "El fondo con IA no está activado";

    @Override
    public Resultado generar(String escena) {
        return Resultado.sinLlamada(MOTIVO);
    }

    @Override
    public boolean disponible() {
        return false;
    }
}
