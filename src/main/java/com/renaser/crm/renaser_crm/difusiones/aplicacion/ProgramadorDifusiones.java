package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * El reloj de las difusiones: cada minuto envía una tanda (hasta 20, {@code renaser.difusiones.lote}). No se solapa consigo
 * mismo. Nace apagado: se enciende con {@code renaser.difusiones.habilitado=true} ({@code RENASER_DIFUSIONES_HABILITADO}).
 */
@Component
@ConditionalOnProperty(name = "renaser.difusiones.habilitado", havingValue = "true")
public class ProgramadorDifusiones {

    private static final Logger log = LoggerFactory.getLogger(ProgramadorDifusiones.class);

    private final EnviarDifusiones enviar;
    private final Clock reloj;
    private final AtomicBoolean enMarcha = new AtomicBoolean();

    public ProgramadorDifusiones(EnviarDifusiones enviar, Clock reloj) {
        this.enviar = enviar;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.difusiones.intervalo-ms:60000}",
               initialDelayString = "${renaser.difusiones.intervalo-ms:60000}")
    public void revisar() {
        if (!enMarcha.compareAndSet(false, true)) {
            return;
        }
        try {
            enviar.enviar(reloj.instant());
        } catch (RuntimeException e) {
            log.warn("difusion.vuelta_fallo causa={}", e.toString());
        } finally {
            enMarcha.set(false);
        }
    }
}
