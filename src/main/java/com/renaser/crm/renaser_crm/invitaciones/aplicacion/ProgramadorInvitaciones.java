package com.renaser.crm.renaser_crm.invitaciones.aplicacion;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * El reloj de las invitaciones: cada minuto envía una tanda (hasta 20, {@code renaser.invitaciones.lote}). No se solapa
 * consigo mismo. Se apaga con {@code renaser.invitaciones.habilitado=false}.
 */
@Component
@ConditionalOnProperty(name = "renaser.invitaciones.habilitado", havingValue = "true", matchIfMissing = true)
public class ProgramadorInvitaciones {

    private static final Logger log = LoggerFactory.getLogger(ProgramadorInvitaciones.class);

    private final EnviarInvitaciones enviar;
    private final Clock reloj;
    private final AtomicBoolean enMarcha = new AtomicBoolean();

    public ProgramadorInvitaciones(EnviarInvitaciones enviar, Clock reloj) {
        this.enviar = enviar;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.invitaciones.intervalo-ms:60000}",
               initialDelayString = "${renaser.invitaciones.intervalo-ms:60000}")
    public void revisar() {
        if (!enMarcha.compareAndSet(false, true)) {
            return;
        }
        try {
            enviar.enviar(reloj.instant());
        } catch (RuntimeException e) {
            log.warn("invitacion.vuelta_fallo causa={}", e.toString());
        } finally {
            enMarcha.set(false);
        }
    }
}
