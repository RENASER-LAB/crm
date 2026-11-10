package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Mientras alguna plantilla espera a Meta, pregunta cada poco por su estado.
 *
 * <p>El webhook {@code message_template_status_update} suele llegar antes, pero depende de que el
 * campo esté suscrito en la app de Meta; esto es la red por si no. Sin ninguna en revisión no se
 * llama a Meta. Se apaga con {@code renaser.plantillas.seguimiento-cron: "-"} (los tests).
 *
 * <p>Clase aparte de {@link GestionPlantillas} para que {@code sincronizar()} pase por el proxy y
 * tenga su transacción.
 */
@Component
public class SeguimientoPlantillas {

    private static final Logger log = LoggerFactory.getLogger(SeguimientoPlantillas.class);

    private final GestionPlantillas gestion;

    public SeguimientoPlantillas(GestionPlantillas gestion) {
        this.gestion = gestion;
    }

    @Scheduled(cron = "${renaser.plantillas.seguimiento-cron:*/30 * * * * *}")
    public void revisar() {
        if (gestion.hayEnRevision()) {
            try {
                gestion.sincronizar();
            } catch (RuntimeException e) {
                log.warn("plantillas.seguimiento.error tipo={} detalle={}", e.getClass().getSimpleName(), e.getMessage());
            }
        }
        // Las de la cuenta de WhatsApp de otro número se siguen una por una (spec 032): si el bot no contesta, se sigue
        // con la siguiente y se reintenta en la próxima vuelta.
        for (java.util.UUID cuenta : gestion.cuentasEnRevision()) {
            try {
                gestion.sincronizar(cuenta);
            } catch (RuntimeException e) {
                log.warn("plantillas.seguimiento.error cuenta={} tipo={} detalle={}", cuenta,
                        e.getClass().getSimpleName(), e.getMessage());
            }
        }
    }
}
