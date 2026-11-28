package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.Variantes;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;

/** La bienvenida de la campaña de donde vino la persona; si no tiene, la de su evento (specs/019). */
@Service
public class BienvenidaDeCampanas implements BienvenidaDe {

    private final Bienvenidas bienvenidas;
    private final AtribucionSink atribuciones;

    public BienvenidaDeCampanas(Bienvenidas bienvenidas, AtribucionSink atribuciones) {
        this.bienvenidas = bienvenidas;
        this.atribuciones = atribuciones;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BienvenidaDe.Plan> para(UUID asistenteId, UUID eventoId) {
        return atribuciones.ultimaDe(asistenteId)
                .flatMap(c -> bienvenidas.de(Bienvenida.Dueno.CAMPANA, c.campanaId()))
                .or(() -> bienvenidas.de(Bienvenida.Dueno.EVENTO, eventoId))
                .map(b -> paraEnviar(b, asistenteId));
    }

    /**
     * El texto de cada paso es la redacción que le toca a esta persona (spec 044, G9): estable, con la semilla de la persona y el paso, y repartida
     * entre las redacciones. Con una sola, es el texto de siempre.
     */
    static BienvenidaDe.Plan paraEnviar(Bienvenida b, UUID asistenteId) {
        return new BienvenidaDe.Plan(
                b.orden() == Bienvenida.Orden.ANTES_DE_LA_ENTRADA,
                b.pasos().stream().map(p -> new BienvenidaDe.Paso(p.posicion(), p.tipo().name(),
                        p.extras().isEmpty() ? p.texto() : Variantes.elegir(p.redacciones(), asistenteId + ":bienvenida:" + p.posicion()),
                        p.archivo() == null ? null : p.archivo().clave(), p.archivo() == null ? null : p.archivo().nombre(),
                        p.archivo() == null ? null : p.archivo().mime(), p.plantillaRespaldo())).toList());
    }
}
