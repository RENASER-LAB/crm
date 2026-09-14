package com.renaser.crm.renaser_crm.consent;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Baja: fila en {@code supresion_global} <b>por teléfono</b> y estado {@code BAJA} en todos los
 * asistentes con ese número, en cualquier evento.
 *
 * <p>Por eso un registro nuevo con el mismo teléfono devuelve {@code 422 SUPRIMIDO}: la clave de la
 * supresión no es el asistente.
 */
@Component
public class SupresionListener {

    private static final Logger log = LoggerFactory.getLogger(SupresionListener.class);
    private static final String ACTOR = "consent";

    private final SupresionGlobalRepository supresiones;
    private final ConsentimientoRepository consentimientos;
    private final AsistenteRepository asistentes;
    private final AsistenteService asistenteService;
    private final TelefonoNormalizador normalizador;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public SupresionListener(SupresionGlobalRepository supresiones,
                             ConsentimientoRepository consentimientos,
                             AsistenteRepository asistentes, AsistenteService asistenteService,
                             TelefonoNormalizador normalizador, AuditoriaService auditoria,
                             Clock reloj) {
        this.supresiones = supresiones;
        this.consentimientos = consentimientos;
        this.asistentes = asistentes;
        this.asistenteService = asistenteService;
        this.normalizador = normalizador;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alSolicitarBaja(AsistenteSolicitoBaja evento) {
        String telefono;
        try {
            telefono = normalizador.normalizar(evento.telefono());
        } catch (TelefonoInvalidoException e) {
            auditoria.registrar(ACTOR, Acciones.SUPRESION, "TELEFONO", null, "TELEFONO_INVALIDO",
                    "{\"crudo\":\"" + evento.telefono() + "\"}");
            return;
        }
        suprimir(telefono, "SOLICITUD_USUARIO", "WHATSAPP");
    }

    /** También lo usa la consola si alguien pide la baja por otro canal. */
    @Transactional
    public void suprimir(String telefonoNormalizado, String motivo, String origen) {
        if (!supresiones.existsByTelefonoNormalizado(telefonoNormalizado)) {
            supresiones.save(new SupresionGlobal(telefonoNormalizado, motivo, origen,
                    reloj.instant()));
        }
        List<Asistente> afectados = asistentes.findByTelefonoNormalizado(telefonoNormalizado);
        for (Asistente asistente : afectados) {
            consentimientos.findByAsistenteIdOrderByOtorgadoEnDesc(asistente.getId())
                    .forEach(c -> c.revocar(reloj.instant()));
            asistenteService.darDeBaja(asistente.getId(), ACTOR, motivo);
        }
        auditoria.registrarConClave(ACTOR, Acciones.SUPRESION, "TELEFONO", null,
                telefonoNormalizado, motivo, "{\"asistentes\":" + afectados.size() + "}");
        log.info("Supresión global de {} ({} asistentes a BAJA)", telefonoNormalizado,
                afectados.size());
    }
}
