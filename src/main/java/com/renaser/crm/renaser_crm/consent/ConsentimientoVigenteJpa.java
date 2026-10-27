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
        return consentimientos.existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(asistenteId);
    }
}
