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

    public record VarianteJson(int indice, String texto, int envios, int medidos, int avanzaron, Double tasaDeAvance) {
    }

    public record ExperimentoJson(UUID id, UUID marcaId, UUID campanaId, String flujo, String paso, String estado, String veredicto,
                                  Integer ganadora, int faltan, List<VarianteJson> variantes) {
        static ExperimentoJson de(Resumen r) {
            return new ExperimentoJson(r.id(), r.marcaId(), r.campanaId(), r.flujo(), r.paso(), r.estado(), r.veredicto(), r.ganadora(),
                    r.faltan(), List.of(variante(0, r.varianteA(), r.enviosA(), r.medidosA(), r.avanzaronA()),
                            variante(1, r.varianteB(), r.enviosB(), r.medidosB(), r.avanzaronB())));
        }

        private static VarianteJson variante(int indice, String texto, int envios, int medidos, int avanzaron) {
            return new VarianteJson(indice, texto, envios, medidos, avanzaron, medidos == 0 ? null : (double) avanzaron / medidos);
        }
    }

    public record ListaJson(List<ExperimentoJson> items, int total) {
    }

    @GetMapping
    public ListaJson listar(@RequestParam UUID marcaId) {
        var items = experimentos.deLaMarca(marcaId).stream().map(ExperimentoJson::de).toList();
        return new ListaJson(items, items.size());
    }

    @GetMapping("/{id}")
    public ExperimentoJson ver(@PathVariable UUID id) {
        return experimentos.experimento(id).map(ExperimentoJson::de)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe ese experimento."));
    }
}
