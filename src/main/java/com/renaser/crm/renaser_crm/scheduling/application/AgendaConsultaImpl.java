package com.renaser.crm.renaser_crm.scheduling.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.scheduling.AgendaConsulta;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;

@Service
public class AgendaConsultaImpl implements AgendaConsulta {

    private final EnvioProgramadoRepository agenda;

    public AgendaConsultaImpl(EnvioProgramadoRepository agenda) {
        this.agenda = agenda;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EnvioAgendado> de(UUID asistenteId) {
        return agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId).stream()
                .map(AgendaConsultaImpl::aVista)
                .toList();
    }

    private static EnvioAgendado aVista(EnvioProgramadoEntity fila) {
        return new EnvioAgendado(
                fila.getId(),
                fila.getPlantilla(),
                fila.getOffsetMin(),
                fila.getSendAt(),
                fila.getEstado().name(),
                fila.isTarde(),
                fila.getMotivo() == null ? "" : fila.getMotivo());
    }
}
