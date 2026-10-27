package com.renaser.crm.renaser_crm.cupos;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.shared.events.AsistenteEstadoCambiado;
import com.renaser.crm.renaser_crm.shared.dto.Estado;

/**
 * Lo asíncrono de los cupos, sin broker: una tarea que suelta las reservas vencidas y un oyente que libera los cupos de
 * quien cancela. Segura con varias instancias y repetida: cada reserva se cierra en su propia transacción con la fila de
 * la campaña bloqueada, y una segunda pasada ya no la encuentra {@code RESERVADO}.
 */
@Component
public class TareaDeCupos {

    private static final Logger log = LoggerFactory.getLogger(TareaDeCupos.class);

    private final Cupos cupos;
    private final CuposProperties propiedades;
    private final Clock reloj;

    public TareaDeCupos(Cupos cupos, CuposProperties propiedades, Clock reloj) {
        this.cupos = cupos;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.cupos.soltar-intervalo-ms:30000}",
               initialDelayString = "${renaser.cupos.soltar-intervalo-ms:30000}")
    public int soltarVencidas() {
        Instant ahora = reloj.instant();
        int soltadas = 0;
        for (UUID[] par : cupos.reservasVencidas(ahora, propiedades.lote())) {
            try {
                if (cupos.liberarVencida(par[0], par[1], ahora)) {
                    soltadas++;
                }
            } catch (RuntimeException e) {
                log.warn("cupos.soltar_fallo campana={} asistente={} causa={}", par[0], par[1], e.toString());
            }
        }
        return soltadas;
    }

    /** Cancelación o baja por cualquier camino (chat, consola, reembolso): el cupo queda libre. */
    @EventListener
    public void alCambiarEstado(AsistenteEstadoCambiado evento) {
        if (evento.a() == Estado.CANCELADO || evento.a() == Estado.BAJA) {
            cupos.soltarDePersona(evento.asistenteId(), reloj.instant());
        }
    }
}
