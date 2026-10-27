package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.ports.CobroDeCampanas;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;

/**
 * Si se paga para entrar, según la campaña con la que llegó la persona o, sin código, según el evento; y cuánto y
 * cómo se cobra una campaña (para el núcleo de pagos).
 *
 * <p>Sin código manda el evento: si todas sus campañas vigentes son de pago, inscribirse ahí es de pago
 * (cierra la inscripción por el menú del bot en un evento de pago). Un evento mixto o sin campañas no
 * exige pago: sin saber de qué campaña viene, no se le niega la entrada a quien venía por la gratuita.
 */
@Service
public class CobroCampanasJpa implements CobroDeCampanas, CondicionesDeCobro {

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

    @Override
    @Transactional(readOnly = true)
    public Optional<Cobro> de(UUID campanaId) {
        return campanas.findById(campanaId).filter(c -> !c.archivada())
                .map(c -> new Cobro(c.getId(), c.getEventoId(), c.dePago(),
                        c.getModoCobro() == CondicionesCampana.ModoCobro.CRM, c.getPrecio(), c.getMoneda()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Cobro> unicaQueCobraElCrm(UUID eventoId) {
        List<Cobro> cobran = campanas.findByEventoIdOrderByCreadoEnAsc(eventoId).stream()
                .filter(c -> !c.archivada())
                .map(c -> de(c.getId()))
                .flatMap(Optional::stream)
                .filter(c -> c.dePago() && c.cobraElCrm())
                .toList();
        // Una sola, o varias que ofrecen lo mismo (mismo precio y moneda): da igual cuál, se cobra lo mismo. Con
        // ofertas distintas no se adivina: la persona elige (specs/021).
        return !cobran.isEmpty() && cobran.stream().allMatch(c -> mismaOferta(c, cobran.getFirst()))
                ? Optional.of(cobran.getFirst()) : Optional.empty();
    }

    private static boolean mismaOferta(Cobro a, Cobro b) {
        return a.precio() != null && b.precio() != null && a.precio().compareTo(b.precio()) == 0
                && java.util.Objects.equals(a.moneda(), b.moneda());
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
