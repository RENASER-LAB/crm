package com.renaser.crm.renaser_crm.scheduling.application;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Qué envíos se suprimen al despertar, según el estado actual de la persona.
 *
 * <p>Un envío suprimido <b>no se borra</b>: queda en {@code SUPRIMIDO} con motivo. Esto es lo
 * que permite responder meses después por qué alguien no recibió un mensaje.
 *
 * <p>Las reglas están en un solo sitio y todas son configurables, porque una de ellas es
 * discutible y el equipo tiene que poder verla.
 */
@Component
public class ReglasSupresion {

    private final SchedulingProperties propiedades;

    public ReglasSupresion(SchedulingProperties propiedades) {
        this.propiedades = propiedades;
    }

    /**
     * @return el motivo de supresión, o {@code empty} si el envío debe seguir adelante
     */
    public Optional<String> motivo(EnvioProgramadoEntity fila, EventConfig config, MessagingContext contexto) {
        Estado estado = contexto.inscripcion() == null ? null : contexto.inscripcion().estado();
        if (estado == null) {
            return Optional.empty();
        }

        // Red de seguridad: la cascada de AsistenteEstadoCambiado ya debería haber cancelado
        // estas filas. Si una llega hasta aquí, no sale igualmente.
        if (estado == Estado.CANCELADO || estado == Estado.BAJA) {
            return Optional.of("estado " + estado + " al despertar");
        }

        // «Confirmo» en la entrada de un día (specs/021) vale como confirmar ese día.
        boolean confirmado = estado == Estado.CONFIRMADO || diaConfirmado(fila, contexto);
        if (esRecordatorioMasLejano(fila, config)
                && confirmado
                && propiedades.supresion().recordatorioLejanoSiConfirmado()) {
            return Optional.of("CONFIRMADO: recordatorio mas lejano suprimido (regla P1-canal-y-agenda)");
        }

        if (fila.getPlantilla().equals(config.plantillas().encuesta())
                && estado == Estado.NO_SHOW
                && propiedades.supresion().encuestaSiNoShow()) {
            return Optional.of("NO_SHOW: no se pide feedback de un evento al que no asistio");
        }

        return Optional.empty();
    }

    private static boolean diaConfirmado(EnvioProgramadoEntity fila, MessagingContext contexto) {
        return fila.getDiaEventoId() != null
                && contexto.inscripcion().diasConfirmados().contains(fila.getDiaEventoId());
    }

    /**
     * El «recordatorio de −2 h» del contrato es, de forma general, el primero de
     * {@code recordatorios_min}: el más alejado del inicio. Expresarlo así —y no como el número
     * 120— es lo que hace que la regla también valga en la demo, donde los offsets son 4 y 3
     * minutos.
     */
    private static boolean esRecordatorioMasLejano(EnvioProgramadoEntity fila, EventConfig config) {
        if (!fila.getPlantilla().equals(config.plantillas().recordatorio())) {
            return false;
        }
        if (config.recordatoriosMin() == null || config.recordatoriosMin().isEmpty()) {
            return false;
        }
        int masLejano = config.recordatoriosMin().stream().mapToInt(Integer::intValue).max().orElse(0);
        return fila.getOffsetMin() == -masLejano;
    }
}
