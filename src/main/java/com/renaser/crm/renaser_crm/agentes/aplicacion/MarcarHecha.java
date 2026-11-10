package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Medicion;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El equipo marca la tarea como hecha (spec 032, D-04 y D-07, decidido por Ricardo el 11/11/2026). En ese momento se guarda
 * la línea base (la cifra objetivo en las 2 semanas anteriores a «hecha», fechas de Lima, ambas incluidas) y empieza la
 * medición a los 7 y 14 días.
 */
@Service
public class MarcarHecha {

    private final RepositorioDePropuestas repositorio;
    private final FuenteDeCifrasDeMarca cifras;
    private final Bitacora bitacora;
    private final Clock reloj;
    private final ZoneId zona;

    public MarcarHecha(RepositorioDePropuestas repositorio, FuenteDeCifrasDeMarca cifras, Bitacora bitacora, Clock reloj,
                       ZoneId zona) {
        this.repositorio = repositorio;
        this.cifras = cifras;
        this.bitacora = bitacora;
        this.reloj = reloj;
        this.zona = zona;
    }

    @Transactional
    public PropuestaDeMejoraVista marcar(UUID id, String quien) {
        PropuestaDeMejoraVista p = repositorio.propuesta(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
        LocalDate hoy = reloj.instant().atZone(zona).toLocalDate();
        LocalDate baseHasta = hoy.minusDays(1);
        LocalDate baseDesde = hoy.minusDays(Medicion.DIAS_DE_LINEA_BASE);
        BigDecimal base = null;
        if (p.cifraObjetivo() != null) {
            base = cifras.deMarca(p.marcaId(), baseDesde, baseHasta).map(c -> c.cifras().get(p.cifraObjetivo())).orElse(null);
        }
        if (!repositorio.marcarHecha(id, base, baseDesde, baseHasta, reloj.instant())) {
            throw new OperacionNoPermitidaException("Solo se puede marcar hecha una tarea aprobada que todavía no se hizo.");
        }
        bitacora.mejoraDecision(quien, id, "HECHA");
        return repositorio.propuesta(id).orElseThrow();
    }
}
