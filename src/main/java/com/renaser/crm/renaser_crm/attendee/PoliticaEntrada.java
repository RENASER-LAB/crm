package com.renaser.crm.renaser_crm.attendee;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.ports.ListaDeEspera;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;

/**
 * La única regla que decide si alguien puede tener entrada (specs/018, R0): <b>sin pago no hay entrada</b>.
 *
 * <p>Quien se inscribió en algo gratuito siempre puede. Quien se inscribió en algo de pago, solo con un pago
 * confirmado. Quien espera un cupo (specs/023) tampoco la tiene. Confirmar, emitir y reemitir entradas pasan por aquí, así que ningún botón ni operación puede
 * saltársela. La persona igual queda guardada: es un interesado al que se le puede ofrecer otro evento.
 */
@Service
public class PoliticaEntrada {

    private final AsistenteRepository asistentes;
    private final PagosConfirmados pagos;
    private final ListaDeEspera espera;

    public PoliticaEntrada(AsistenteRepository asistentes, PagosConfirmados pagos, ListaDeEspera espera) {
        this.asistentes = asistentes;
        this.pagos = pagos;
        this.espera = espera;
    }

    @Transactional(readOnly = true)
    public boolean puedeTenerEntrada(UUID asistenteId) {
        return asistentes.findById(asistenteId)
                .map(a -> !espera.enEspera(asistenteId) && (!a.isRequierePago() || pagos.tienePagoConfirmado(asistenteId)))
                .orElse(false);
    }

    /** Igual que {@link #puedeTenerEntrada}, pero corta con {@link EntradaSinPagoException}. */
    public void exigirEntradaPermitida(UUID asistenteId) {
        if (!puedeTenerEntrada(asistenteId)) {
            throw new EntradaSinPagoException(asistenteId);
        }
    }
}
