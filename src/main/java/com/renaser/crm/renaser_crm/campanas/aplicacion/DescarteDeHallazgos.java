package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.HallazgoRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Una persona decide que un hallazgo no aplica (FR-011, constitución VII). Sin motivo de 5–500
 * caracteres no hay descarte (400), y el motivo queda dos veces: en el hallazgo, para que la
 * consola lo enseñe, y en la auditoría de solo inserción, que es la que no se puede tocar.
 */
@Service
public class DescarteDeHallazgos {

    private final HallazgoRepository hallazgos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public DescarteDeHallazgos(HallazgoRepository hallazgos, AuditoriaService auditoria, Clock reloj) {
        this.hallazgos = hallazgos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Hallazgo descartar(UUID hallazgoId, String motivo) {
        Hallazgo hallazgo = hallazgos.findById(hallazgoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el hallazgo " + hallazgoId));
        hallazgo.descartar(motivo, GestionCampanas.ACTOR, reloj.instant());
        auditoria.registrar(GestionCampanas.ACTOR, Acciones.HALLAZGO_DESCARTADO, "HALLAZGO", hallazgoId,
                hallazgo.getMotivoDescarte(),
                "{\"tipo\":\"" + hallazgo.getTipo() + "\",\"revision\":\"" + hallazgo.getRevisionId() + "\"}");
        return hallazgo;
    }
}
