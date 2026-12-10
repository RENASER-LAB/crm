package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana.Modalidad;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.ModalidadDeInscripcion;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Si la inscripción es a una campaña VIRTUAL (spec 047, B4): por la atribución de la persona o, sin ella, por el evento. */
@Service
public class ModalidadDeCampanas implements ModalidadDeInscripcion {

    private final AtribucionSink atribucion;
    private final CampanaRepository campanas;

    public ModalidadDeCampanas(AtribucionSink atribucion, CampanaRepository campanas) {
        this.atribucion = atribucion;
        this.campanas = campanas;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean esVirtual(UUID asistenteId, UUID eventoId) {
        var atribuida = atribucion.ultimaDe(asistenteId).map(AtribucionSink.CampanaAtribuida::campanaId)
                .flatMap(campanas::findById);
        if (atribuida.isPresent()) {
            return atribuida.get().getModalidad() == Modalidad.VIRTUAL;
        }
        List<Campana> vigentes = campanas.findByEventoIdOrderByCreadoEnAsc(eventoId).stream().filter(c -> !c.archivada()).toList();
        return !vigentes.isEmpty() && vigentes.stream().allMatch(c -> c.getModalidad() == Modalidad.VIRTUAL);
    }
}
