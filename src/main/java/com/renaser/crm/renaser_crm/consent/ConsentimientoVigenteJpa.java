package com.renaser.crm.renaser_crm.consent;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.ports.ConsentimientoVigente;

@Service
class ConsentimientoVigenteJpa implements ConsentimientoVigente {

    private final ConsentimientoRepository consentimientos;

    ConsentimientoVigenteJpa(ConsentimientoRepository consentimientos) {
        this.consentimientos = consentimientos;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean tiene(UUID asistenteId) {
        // Solo quien eligió «sin recibir mensajes» (un consentimiento no aceptado y ninguno aceptado después) deja de
        // tenerlo; quien no tiene ninguna fila sigue como antes de la spec 021.
        return consentimientos.existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(asistenteId)
                || !consentimientos.existsByAsistenteIdAndAceptadoFalse(asistenteId);
    }
}
