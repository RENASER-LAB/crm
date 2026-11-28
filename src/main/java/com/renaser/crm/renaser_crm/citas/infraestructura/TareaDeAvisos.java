package com.renaser.crm.renaser_crm.citas.infraestructura;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** El reloj de los avisos de cita: cada 30 s (configurable) llama al barrido. Apagable con {@code renaser.citas.avisos-programados=false}. */
@Component
@ConditionalOnProperty(name = "renaser.citas.avisos-programados", havingValue = "true", matchIfMissing = true)
class TareaDeAvisos {

    private final EnvioDeAvisos avisos;

    TareaDeAvisos(EnvioDeAvisos avisos) {
        this.avisos = avisos;
    }

    @Scheduled(fixedDelayString = "${renaser.citas.avisos-intervalo-ms:30000}", initialDelayString = "${renaser.citas.avisos-intervalo-ms:30000}")
    void barrer() {
        avisos.procesar();
    }
}
