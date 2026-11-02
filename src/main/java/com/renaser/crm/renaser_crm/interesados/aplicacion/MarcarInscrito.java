package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Quien se inscribe (por la landing, por el chat o por donde sea) deja de ser un interesado de ese evento. Escucha
 * {@link AsistenteRegistrado} después de confirmada la inscripción y en su propia transacción: un fallo aquí no la
 * deshace. Si algo se pierde, el programador lo corrige al decidir (regla 5).
 */
@Component
public class MarcarInscrito {

    private static final Logger log = LoggerFactory.getLogger(MarcarInscrito.class);

    private final RepositorioInteresados repositorio;
    private final CatalogoDeEventos catalogo;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public MarcarInscrito(RepositorioInteresados repositorio, CatalogoDeEventos catalogo, AuditoriaService auditoria,
                          Clock reloj) {
        this.repositorio = repositorio;
        this.catalogo = catalogo;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alRegistrarse(AsistenteRegistrado evento) {
        try {
            catalogo.asistente(evento.asistenteId()).flatMap(a -> repositorio.porTelefonoYEvento(a.telefono(), a.eventoId()))
                    .ifPresent(this::inscribir);
        } catch (RuntimeException e) {
            log.warn("interes.inscrito_fallo asistente={} causa={}", evento.asistenteId(), e.toString());
        }
    }

    private void inscribir(Interesado i) {
        Instant ahora = reloj.instant();
        List<java.util.UUID> id = List.of(i.id());
        int cambios = repositorio.cambiar(id, EstadoInteresado.ESPERANDO, EstadoInteresado.INSCRITO, "registrado", ahora)
                + repositorio.cambiar(id, EstadoInteresado.OFRECIDO, EstadoInteresado.INSCRITO, "registrado", ahora);
        if (cambios > 0) {
            auditoria.registrarConClave("sistema", Acciones.INTERESADO_CERRADO, "INTERESADO", i.id(),
                    Telefonos.huella(i.telefono()), "registrado", "{\"estado\":\"INSCRITO\"}");
        }
    }
}
