package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.shared.ports.InstruccionesDelAgente;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** El coach aplica y revierte instrucciones con el versionado de la 041 ({@link GestionAgente}): no hay otro. */
@Service
class InstruccionesParaElCoach implements InstruccionesDelAgente {

    private final GestionAgente agente;

    InstruccionesParaElCoach(GestionAgente agente) {
        this.agente = agente;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Integer> versionVigente(UUID marcaId) {
        return Optional.ofNullable(agente.ver(marcaId).version());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> instrucciones(UUID marcaId) {
        var v = agente.ver(marcaId);
        return v.version() == null ? Optional.empty() : Optional.of(v.instrucciones());
    }

    @Override
    @Transactional
    public int guardar(UUID marcaId, Integer versionBase, String instrucciones, String actor) {
        return agente.guardar(marcaId, versionBase, instrucciones, agente.ver(marcaId).textos(), actor).version();
    }

    @Override
    @Transactional
    public int restaurar(UUID marcaId, int n, String actor) {
        return agente.restaurar(marcaId, n, actor).version();
    }
}
