package com.renaser.crm.renaser_crm.interesados.aplicacion;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * El reloj de los interesados: cada minuto decide qué mensajes toca pedir y se los pide al bot. Solo orquesta; las reglas
 * viven en {@code dominio} y cada paso en su caso de uso. No se solapa consigo mismo.
 */
@Component
public class ProgramadorInteresados {

    private static final Logger log = LoggerFactory.getLogger(ProgramadorInteresados.class);

    private final DecidirMensajesDeInteres decidir;
    private final EnviarMensajesDeInteres enviar;
    private final Clock reloj;
    private final AtomicBoolean enMarcha = new AtomicBoolean();

    public ProgramadorInteresados(DecidirMensajesDeInteres decidir, EnviarMensajesDeInteres enviar, Clock reloj) {
        this.decidir = decidir;
        this.enviar = enviar;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.interesados.intervalo-ms:60000}",
               initialDelayString = "${renaser.interesados.intervalo-ms:60000}")
    public void revisar() {
        if (!enMarcha.compareAndSet(false, true)) {
            return;
        }
        try {
            decidir.decidir(reloj.instant());
            enviar.enviar(reloj.instant());
        } catch (RuntimeException e) {
            log.warn("interes.vuelta_fallo causa={}", e.toString());
        } finally {
            enMarcha.set(false);
        }
    }
}
