package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.shared.ports.CifrasDeLaMarca;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** El coach cita las mismas cifras de la marca que el reporte de la 032 ({@link FuenteDeCifrasDeMarca}): no hay otro cálculo. */
@Service
class CifrasParaElCoach implements CifrasDeLaMarca {

    private final FuenteDeCifrasDeMarca marcas;

    CifrasParaElCoach(FuenteDeCifrasDeMarca marcas) {
        this.marcas = marcas;
    }

    @Override
    public Optional<Cifras> de(UUID marcaId, LocalDate desde, LocalDate hasta) {
        return marcas.marca(marcaId).flatMap(m -> marcas.deMarca(marcaId, desde, hasta).map(c -> new Cifras(m.nombre(), c.cifras())));
    }
}
