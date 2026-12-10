package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Las plantillas APROBADAS de la cuenta de un número, tal como las guarda {@link GestionPlantillas} (spec 046, FR-010). */
@Component
class PlantillasAprobadasDeGestion implements PlantillasAprobadas {

    private final GestionPlantillas gestion;

    PlantillasAprobadasDeGestion(GestionPlantillas gestion) {
        this.gestion = gestion;
    }

    @Override
    public List<Aprobada> de(UUID cuentaId) {
        return gestion.listar(cuentaId).stream()
                .filter(v -> EstadoRevision.APROBADA.name().equals(v.estado()))
                .map(v -> new Aprobada(v.nombre(), v.idioma(), v.categoria(), v.cuerpo() == null ? "" : v.cuerpo(), v.variables(),
                        v.botones() == null ? List.of() : v.botones()))
                .toList();
    }
}
