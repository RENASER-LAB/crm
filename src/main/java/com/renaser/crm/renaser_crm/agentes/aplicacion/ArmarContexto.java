package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Arma el contexto de una tarea según su alcance: un evento (spec 028) o una marca con propuestas (spec 032). Las cifras
 * las calcula el CRM; aquí solo se juntan con las instrucciones y los resultados de propuestas anteriores.
 */
@Service
public class ArmarContexto {

    /** Cuántos resultados anteriores se le cuentan a la IA (FR-010). */
    static final int RESULTADOS_PREVIOS = 8;

    private final FuenteDeCifras cifrasDeEvento;
    private final FuenteDeCifrasDeMarca cifrasDeMarca;
    private final FuenteDeInstrucciones instrucciones;
    private final RepositorioDePropuestas propuestas;
    private final AgentesProperties propiedades;

    public ArmarContexto(FuenteDeCifras cifrasDeEvento, FuenteDeCifrasDeMarca cifrasDeMarca,
                         FuenteDeInstrucciones instrucciones, RepositorioDePropuestas propuestas,
                         AgentesProperties propiedades) {
        this.cifrasDeEvento = cifrasDeEvento;
        this.cifrasDeMarca = cifrasDeMarca;
        this.instrucciones = instrucciones;
        this.propuestas = propuestas;
        this.propiedades = propiedades;
    }

    /** Vacío si el evento o la marca ya no existen. */
    public Optional<ContextoDeTarea> para(Tarea tarea) {
        if (Tarea.MARCA.equals(tarea.alcanceTipo())) {
            return deMarca(tarea);
        }
        return cifrasDeEvento.deEvento(tarea.alcanceId(), tarea.desde(), tarea.hasta())
                .map(c -> new ContextoDeTarea(c, instrucciones.actuales(), 0, List.of()));
    }

    private Optional<ContextoDeTarea> deMarca(Tarea tarea) {
        var marca = cifrasDeMarca.marca(tarea.alcanceId());
        if (marca.isEmpty()) {
            return Optional.empty();
        }
        return cifrasDeMarca.deMarca(tarea.alcanceId(), tarea.desde(), tarea.hasta())
                .map(c -> new ContextoDeTarea(c, instrucciones.deMarca(marca.get().slug()), propiedades.maxPropuestas(),
                        propuestas.resultadosPrevios(tarea.alcanceId(), RESULTADOS_PREVIOS)));
    }
}
