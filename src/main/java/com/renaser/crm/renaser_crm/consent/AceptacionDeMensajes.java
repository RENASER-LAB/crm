package com.renaser.crm.renaser_crm.consent;

import java.time.Clock;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;

/**
 * ACEPTO (specs/021, D2): quien se inscribió sin recibir mensajes acepta ahora. Se guarda un consentimiento nuevo
 * (append-only) con el texto que se le mostró; si ya tenía uno vigente no se repite.
 */
@Service
public class AceptacionDeMensajes {

    private final AsistenteRepository asistentes;
    private final ConsentimientoRepository consentimientos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AceptacionDeMensajes(AsistenteRepository asistentes, ConsentimientoRepository consentimientos,
                                AuditoriaService auditoria, Clock reloj) {
        this.asistentes = asistentes;
        this.consentimientos = consentimientos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** @return true si se registró un consentimiento nuevo */
    @Transactional
    public boolean aceptar(UUID asistenteId, String textoVersion, String textoAceptado, String actor) {
        boolean vivo = asistentes.findById(asistenteId).map(a -> !a.getEstado().esTerminal()).orElse(false);
        if (!vivo || consentimientos.existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(asistenteId)) {
            return false;
        }
        consentimientos.save(new Consentimiento(asistenteId, true, textoVersion, textoAceptado, null,
                CanalOrigen.WHATSAPP, reloj.instant()));
        auditoria.registrar(actor, Acciones.MENSAJES_ACEPTADOS, "ASISTENTE", asistenteId, null, null);
        return true;
    }
}
