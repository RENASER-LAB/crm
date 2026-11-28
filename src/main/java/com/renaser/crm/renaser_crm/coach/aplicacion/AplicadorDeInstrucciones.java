package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.TipoDeCambio;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.InstruccionesDelAgente;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Instrucciones del agente: aplicar es {@code guardar} con la versión base y revertir es {@code restaurar} la previa (versionado de la 041). */
@Component
class AplicadorDeInstrucciones implements AplicadorDeCambio {

    private final InstruccionesDelAgente instrucciones;

    AplicadorDeInstrucciones(InstruccionesDelAgente instrucciones) {
        this.instrucciones = instrucciones;
    }

    @Override
    public TipoDeCambio tipo() {
        return TipoDeCambio.INSTRUCCIONES_DEL_AGENTE;
    }

    @Override
    public Aplicado aplicar(UUID marcaId, Cambio c, String actor) {
        if (c.versionBase() == null) {
            throw new RechazoConCodigoException(409, "version_desactualizada", "La marca no tenía instrucciones cuando se generó el cambio.");
        }
        int creada = instrucciones.guardar(marcaId, c.versionBase(), c.despues(), actor);
        return new Aplicado(creada, c.versionBase(), null);
    }

    @Override
    public java.util.Optional<Integer> versionVigente(UUID marcaId, Cambio c) {
        return instrucciones.versionVigente(marcaId);
    }

    @Override
    public void revertir(UUID marcaId, Cambio c, String actor) {
        instrucciones.restaurar(marcaId, c.versionPrevia(), actor);
    }
}
