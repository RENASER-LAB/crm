package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.ResultadoPrevio;
import java.util.List;

/**
 * Todo lo que el analista recibe para una tarea: las cifras que calculó el CRM, las instrucciones (genéricas y, en una marca,
 * las suyas) y, solo en una marca, cuántas propuestas se piden y cómo les fue a las anteriores.
 */
public record ContextoDeTarea(FuenteDeCifras.Cifras cifras, FuenteDeInstrucciones.Instrucciones instrucciones,
                              int maxPropuestas, List<ResultadoPrevio> resultadosPrevios) {

    public ContextoDeTarea {
        resultadosPrevios = List.copyOf(resultadosPrevios);
    }
}
