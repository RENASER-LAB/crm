package com.renaser.crm.renaser_crm.experimentos.aplicacion;

import com.renaser.crm.renaser_crm.experimentos.dominio.Avance;
import com.renaser.crm.renaser_crm.experimentos.dominio.Ganadora;
import com.renaser.crm.renaser_crm.shared.ports.EtapaDeLaPersona;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * La medición de las 48 horas (spec 043, FR-13 y FR-14): a cada envío que ya cumplió el plazo le guarda la etapa de ese momento y si avanzó, y
 * cierra con su ganadora al experimento que la tenga. No cambia nada del negocio. Cada envío se mide una sola vez, así que repetirla no duplica.
 */
@Service
public class MedirExperimentos {

    private static final Logger log = LoggerFactory.getLogger(MedirExperimentos.class);
    static final Duration PLAZO = Duration.ofHours(48);
    static final int TOPE_POR_VUELTA = 2000;

    private final RepositorioDeExperimentos repositorio;
    private final EtapaDeLaPersona etapas;
    private final Clock reloj;

    MedirExperimentos(RepositorioDeExperimentos repositorio, EtapaDeLaPersona etapas, Clock reloj) {
        this.repositorio = repositorio;
        this.etapas = etapas;
        this.reloj = reloj;
    }

    /** @return cuántos envíos midió */
    public int medirVencidos() {
        Instant ahora = reloj.instant();
        var pendientes = repositorio.pendientesDeMedir(ahora.minus(PLAZO), TOPE_POR_VUELTA);
        Map<UUID, List<RepositorioDeExperimentos.Pendiente>> porMarca = pendientes.stream()
                .collect(Collectors.groupingBy(RepositorioDeExperimentos.Pendiente::marcaId, LinkedHashMap::new, Collectors.toList()));
        Set<UUID> tocados = new LinkedHashSet<>();
        for (var entrada : porMarca.entrySet()) {
            var ahoraPorTelefono = etapas.etapas(entrada.getKey(), entrada.getValue().stream().map(RepositorioDeExperimentos.Pendiente::telefono)
                    .distinct().toList());
            for (var p : entrada.getValue()) {
                String etapa = ahoraPorTelefono.getOrDefault(p.telefono(), p.etapaAlEnviar());
                repositorio.guardarMedicion(p.envioId(), etapa, Avance.avanzo(p.etapaAlEnviar(), etapa), ahora);
                tocados.add(p.experimentoId());
            }
        }
        tocados.forEach(id -> repositorio.experimento(id).filter(r -> "EN_CURSO".equals(r.estado())).ifPresent(r -> {
            var decision = Ganadora.decidir(r.medidosA(), r.avanzaronA(), r.medidosB(), r.avanzaronB());
            if (decision.veredicto() == Ganadora.Veredicto.GANADORA_A) repositorio.declararGanadora(id, 0, ahora);
            if (decision.veredicto() == Ganadora.Veredicto.GANADORA_B) repositorio.declararGanadora(id, 1, ahora);
        }));
        if (!pendientes.isEmpty()) log.info("experimentos.medidos envios={}", pendientes.size());
        return pendientes.size();
    }
}
