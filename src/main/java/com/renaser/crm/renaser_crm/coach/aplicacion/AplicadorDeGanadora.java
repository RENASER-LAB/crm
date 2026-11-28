package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.TipoDeCambio;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca;
import com.renaser.crm.renaser_crm.shared.ports.VariantesDePaso;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Adoptar la ganadora de un A/B: el objetivo es el experimento; solo se aplica si ya tiene ganadora y la conversación de la campaña sigue en la
 * versión con que se generó el cambio. Deja una sola redacción y publica una versión nueva; revertir vuelve a la versión anterior (dos redacciones).
 */
@Component
class AplicadorDeGanadora implements AplicadorDeCambio {

    private final ExperimentosDeLaMarca experimentos;
    private final VariantesDePaso variantes;

    AplicadorDeGanadora(ExperimentosDeLaMarca experimentos, VariantesDePaso variantes) {
        this.experimentos = experimentos;
        this.variantes = variantes;
    }

    @Override
    public TipoDeCambio tipo() {
        return TipoDeCambio.VARIANTE_GANADORA;
    }

    @Override
    public Aplicado aplicar(UUID marcaId, Cambio c, String actor) {
        var e = experimentos.experimento(UUID.fromString(c.objetivo()))
                .filter(x -> x.marcaId().equals(marcaId)).orElseThrow(() -> new RecursoNoEncontradoException("Ese experimento no existe en la marca."));
        if (e.ganadora() == null || e.campanaId() == null) {
            throw new RechazoConCodigoException(409, "sin_ganadora", "El experimento todavía no tiene una variante ganadora.");
        }
        if (c.versionBase() != null && !c.versionBase().equals(variantes.versionVigente(e.campanaId()).orElse(null))) {
            throw new RechazoConCodigoException(409, "version_desactualizada", "La conversación cambió después de generar el informe: pide uno nuevo.");
        }
        var aplicada = variantes.dejarUna(e.campanaId(), e.flujo(), e.paso(), e.ganadora(), actor);
        return new Aplicado(aplicada.versionCreada(), aplicada.versionPrevia(), null);
    }

    @Override
    public java.util.Optional<Integer> versionVigente(UUID marcaId, Cambio c) {
        return experimentos.experimento(UUID.fromString(c.objetivo())).filter(x -> x.campanaId() != null).flatMap(x -> variantes.versionVigente(x.campanaId()));
    }

    @Override
    public void revertir(UUID marcaId, Cambio c, String actor) {
        var e = experimentos.experimento(UUID.fromString(c.objetivo())).orElseThrow(() -> new RecursoNoEncontradoException("Ese experimento ya no existe."));
        variantes.volverAVersion(e.campanaId(), c.versionPrevia(), actor);
    }
}
