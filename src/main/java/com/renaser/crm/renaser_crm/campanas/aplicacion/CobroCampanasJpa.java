package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.ports.CobroDeCampanas;

/**
 * Si se paga para entrar, según la campaña con la que llegó la persona o, sin código, según el evento.
 *
 * <p>Sin código manda el evento: si todas sus campañas vigentes son de pago, inscribirse ahí es de pago
 * (cierra la inscripción por el menú del bot en un evento de pago). Un evento mixto o sin campañas no
 * exige pago: sin saber de qué campaña viene, no se le niega la entrada a quien venía por la gratuita.
 */
@Service
public class CobroCampanasJpa implements CobroDeCampanas {

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;

    public CobroCampanasJpa(CampanaRepository campanas, VarianteRepository variantes) {
        this.campanas = campanas;
        this.variantes = variantes;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean esDePago(UUID eventoId, String codigo) {
        return campanaDelCodigo(codigo)
                .filter(c -> c.getEventoId().equals(eventoId))
                .map(Campana::dePago)
                .orElseGet(() -> todasDePago(eventoId));
    }

    private Optional<Campana> campanaDelCodigo(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            return Optional.empty();
        }
        String limpio = codigo.strip().toLowerCase(Locale.ROOT);
        return variantes.findByCodigo(limpio)
                .map(Variante::getCampanaId)
                .flatMap(campanas::findById)
                .or(() -> campanas.findByCodigo(limpio));
    }

    private boolean todasDePago(UUID eventoId) {
        List<Campana> vigentes = campanas.findByEventoIdOrderByCreadoEnAsc(eventoId).stream()
                .filter(c -> !c.archivada())
                .toList();
        return !vigentes.isEmpty() && vigentes.stream().allMatch(Campana::dePago);
    }
}
