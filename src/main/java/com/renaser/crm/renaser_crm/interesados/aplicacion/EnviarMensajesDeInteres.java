package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.InteresMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Le pide al bot los mensajes que {@link DecidirMensajesDeInteres} dejó pendientes (y reintenta los que no se pudieron
 * pedir), y anota qué contestó. La llamada va fuera de toda transacción. Si el bot no contesta se reintenta con la misma
 * {@code Idempotency-Key}; pasadas 2 horas de la hora prevista, lo pendiente vence (AC-14).
 */
@Service
public class EnviarMensajesDeInteres {

    private static final Logger log = LoggerFactory.getLogger(EnviarMensajesDeInteres.class);
    private static final Duration ESPERA_BASE = Duration.ofMinutes(2);
    private static final Duration ESPERA_MAXIMA = Duration.ofMinutes(15);

    private final RepositorioInteresados repositorio;
    private final InteresAlBot bot;
    private final InteresadosProperties propiedades;
    private final AuditoriaService auditoria;
    private final TransactionTemplate transaccion;

    public EnviarMensajesDeInteres(RepositorioInteresados repositorio, InteresAlBot bot,
                                   InteresadosProperties propiedades, AuditoriaService auditoria,
                                   PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.bot = bot;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** @return cuántos mensajes se le pidieron al bot en esta vuelta */
    public int enviar(Instant ahora) {
        int pedidos = 0;
        for (InteresMensaje m : repositorio.pendientes(ahora, propiedades.lote())) {
            try {
                pedidos += enviarUno(m, ahora) ? 1 : 0;
            } catch (RuntimeException e) {
                log.warn("interes.envio_fallo mensaje={} causa={}", m.id(), e.toString());
            }
        }
        return pedidos;
    }

    private boolean enviarUno(InteresMensaje m, Instant ahora) {
        if (ahora.isAfter(m.debidoEn().plus(propiedades.reintento()))) {
            transaccion.executeWithoutResult(s -> cerrar(m, EstadoMensaje.VENCIDO, null, "bot_no_disponible",
                    null, EstadoInteresado.VENCIDO, "bot_no_disponible", ahora));
            return false;
        }
        Optional<InteresMensaje> vigente = soloLoQueSigue(m, ahora);
        if (vigente.isEmpty()) {
            return false;
        }
        InteresAlBot.Respuesta r;
        try {
            r = bot.pedir(vigente.get().solicitud());
        } catch (InteresAlBot.NoDisponible e) {
            Duration espera = ESPERA_BASE.multipliedBy(m.intentos() + 1L);
            repositorio.reintentar(m.id(), m.intentos() + 1,
                    ahora.plus(espera.compareTo(ESPERA_MAXIMA) > 0 ? ESPERA_MAXIMA : espera), ahora);
            return false;
        }
        if (r.esReprogramable()) {
            // Fuera de horario: sigue pendiente, con el mismo id, y las 2 horas cuentan desde que vuelve a poderse.
            Instant desde = r.retryAfter() != null && r.retryAfter().isAfter(ahora) ? r.retryAfter() : ahora.plus(ESPERA_MAXIMA);
            repositorio.reprogramar(m.id(), desde, r.motivo(), ahora);
            return false;
        }
        transaccion.executeWithoutResult(s -> anotar(m, r, ahora));
        return true;
    }

    /**
     * Antes de reintentar, los eventos que dejaron de esperar (se inscribió, retiró la casilla) salen del mensaje. Sin
     * ninguno, no se manda nada.
     */
    private Optional<InteresMensaje> soloLoQueSigue(InteresMensaje m, Instant ahora) {
        Set<UUID> siguen = Set.copyOf(repositorio.delMensaje(m.id()).stream()
                .filter(i -> i.estado() == EstadoInteresado.ESPERANDO).map(Interesado::eventoId).toList());
        if (siguen.isEmpty()) {
            repositorio.resolverMensaje(m.id(), EstadoMensaje.OMITIDO, null, "sin_eventos", null, ahora);
            return Optional.empty();
        }
        if (siguen.size() == m.eventos().size()) {
            return Optional.of(m);
        }
        List<InteresAlBot.EventoOfrecido> quedan = m.solicitud().eventos().stream()
                .filter(e -> siguen.contains(e.eventoId())).toList();
        var solicitud = ArmadoDeSolicitud.armar(m.id(), m.cuentaId(), "+" + m.solicitud().interlocutor(), m.nombre(), quedan, m.solicitud().consentimiento());
        repositorio.reemplazarSolicitud(m.id(), quedan.stream().map(InteresAlBot.EventoOfrecido::eventoId).toList(),
                solicitud, ahora);
        return Optional.of(new InteresMensaje(m.id(), m.telefono(), m.nombre(), m.cuentaId(),
                quedan.stream().map(InteresAlBot.EventoOfrecido::eventoId).toList(), solicitud, m.estado(),
                m.intentos(), m.debidoEn(), m.proximoIntentoEn()));
    }

    /** Lo que contestó el bot decide cómo termina el mensaje y qué pasa con cada interesado que iba en él. */
    private void anotar(InteresMensaje m, InteresAlBot.Respuesta r, Instant ahora) {
        switch (r.resultado()) {
            case PLANTILLA, MENSAJE -> cerrar(m, EstadoMensaje.ENVIADO, r, null, r.envioId(),
                    EstadoInteresado.OFRECIDO, null, ahora);
            case OMITIDO_YA_CONVERSA -> cerrar(m, EstadoMensaje.OMITIDO, r, r.motivo(), null,
                    EstadoInteresado.DESCARTADO, "ya_conversa", ahora);
            case SUPRIMIDO -> cerrar(m, EstadoMensaje.SUPRIMIDO, r, r.motivo(), null,
                    EstadoInteresado.SUPRIMIDO, "baja", ahora);
            case RECHAZADO -> cerrar(m, EstadoMensaje.RECHAZADO, r, r.motivo(), null,
                    EstadoInteresado.VENCIDO, "rechazado:" + r.motivo(), ahora);
        }
    }

    private void cerrar(InteresMensaje m, EstadoMensaje estado, InteresAlBot.Respuesta r, String motivo, String envioId,
                        EstadoInteresado interesados, String motivoInteresados, Instant ahora) {
        repositorio.resolverMensaje(m.id(), estado, r == null ? null : r.resultado().name(), motivo, envioId, ahora);
        List<UUID> ids = repositorio.delMensaje(m.id()).stream().map(Interesado::id).toList();
        repositorio.cambiar(ids, EstadoInteresado.ESPERANDO, interesados, motivoInteresados, ahora);
        auditoria.registrarConClave("sistema", Acciones.INTERESADO_MENSAJE_RESUELTO, "INTERES_MENSAJE", m.id(),
                Telefonos.huella(m.telefono()), motivo, "{\"estado\":\"%s\",\"resultado\":\"%s\"}".formatted(estado,
                        r == null ? "" : r.resultado()));
    }
}
