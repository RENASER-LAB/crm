package com.renaser.crm.renaser_crm.experimentos.aplicacion;

import com.renaser.crm.renaser_crm.experimentos.dominio.Ganadora;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** El panel A/B (spec 043, FR-15): envíos, medidos, avanzaron y veredicto por experimento. El veredicto lo calcula {@link Ganadora}, no el SQL. */
@Service
class ConsultarExperimentos implements ExperimentosDeLaMarca {

    private final RepositorioDeExperimentos repositorio;

    ConsultarExperimentos(RepositorioDeExperimentos repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Resumen> deLaMarca(UUID marcaId) {
        return repositorio.deLaMarca(marcaId).stream().map(ConsultarExperimentos::conVeredicto).toList();
    }

    /** La pantalla de pruebas A/B no elige marca. */
    @Override
    @Transactional(readOnly = true)
    public List<Resumen> todos() {
        return repositorio.todos().stream().map(ConsultarExperimentos::conVeredicto).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Resumen> experimento(UUID id) {
        return repositorio.experimento(id).map(ConsultarExperimentos::conVeredicto);
    }

    /** Un experimento ya cerrado con ganadora la conserva aunque llegue más gente; el resto se calcula con lo medido hasta ahora. */
    private static Resumen conVeredicto(Resumen r) {
        var d = Ganadora.decidir(r.medidosA(), r.avanzaronA(), r.medidosB(), r.avanzaronB());
        String veredicto = r.ganadora() != null ? (r.ganadora() == 0 ? "GANADORA_A" : "GANADORA_B") : d.veredicto().name();
        return new Resumen(r.id(), r.marcaId(), r.campanaId(), r.clave(), r.flujo(), r.paso(), r.varianteA(), r.varianteB(), r.estado(),
                r.ganadora(), veredicto, d.faltan(), r.enviosA(), r.enviosB(), r.medidosA(), r.medidosB(), r.avanzaronA(), r.avanzaronB());
    }
}
