package com.renaser.crm.renaser_crm.experimentos.web;

import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca.Resumen;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** El panel A/B de la consola (spec 043, C-03, FR-15): envíos, medidos, avanzaron y tasa por variante, y el veredicto. Solo lee. */
@RestController
@RequestMapping("/api/admin/experimentos")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class ExperimentosController {

    private final ExperimentosDeLaMarca experimentos;

    public ExperimentosController(ExperimentosDeLaMarca experimentos) {
        this.experimentos = experimentos;
    }

    /** Forma que consume la consola: variantes con su clave («A» y «B»), tasa 0 a 1 y el veredicto aparte. */
    public record VarianteJson(String clave, String texto, int envios, int medidos, int avanzaron, Double tasa) {
    }

    public record VeredictoJson(String estado, String ganadora, int faltan) {
    }

    public record ExperimentoJson(UUID id, UUID marcaId, UUID campanaId, String nombre, String paso, VeredictoJson veredicto,
                                  List<VarianteJson> variantes) {
        static ExperimentoJson de(Resumen r) {
            String estado = r.veredicto().startsWith("GANADORA") ? "GANADORA" : "FALTAN_ENVIOS".equals(r.veredicto()) ? "EN_CURSO" : "SIN_DIFERENCIA";
            String ganadora = r.ganadora() != null ? (r.ganadora() == 0 ? "A" : "B")
                    : "GANADORA_A".equals(r.veredicto()) ? "A" : "GANADORA_B".equals(r.veredicto()) ? "B" : null;
            return new ExperimentoJson(r.id(), r.marcaId(), r.campanaId(), r.flujo(), r.paso(), new VeredictoJson(estado, ganadora, r.faltan()),
                    List.of(variante("A", r.varianteA(), r.enviosA(), r.medidosA(), r.avanzaronA()),
                            variante("B", r.varianteB(), r.enviosB(), r.medidosB(), r.avanzaronB())));
        }

        private static VarianteJson variante(String clave, String texto, int envios, int medidos, int avanzaron) {
            return new VarianteJson(clave, texto, envios, medidos, avanzaron, medidos == 0 ? null : (double) avanzaron / medidos);
        }
    }

    public record ListaJson(List<ExperimentoJson> items, int total) {
    }

    @GetMapping
    public ListaJson listar(@RequestParam(required = false) UUID marcaId) {
        var items = (marcaId == null ? experimentos.todos() : experimentos.deLaMarca(marcaId)).stream().map(ExperimentoJson::de).toList();
        return new ListaJson(items, items.size());
    }

    @GetMapping("/{id}")
    public ExperimentoJson ver(@PathVariable UUID id) {
        return experimentos.experimento(id).map(ExperimentoJson::de)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe ese experimento."));
    }
}
