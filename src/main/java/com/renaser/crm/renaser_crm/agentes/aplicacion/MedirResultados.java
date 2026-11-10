package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Medicion;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mide las propuestas hechas a los 7 y a los 14 días de marcadas (spec 032, FR-009, D-03 y D-04). Compara la cifra
 * objetivo del período medido con la línea base que se guardó al aprobar y deja el veredicto en {@code agente_resultado}.
 * Idempotente: un plazo ya medido no se toca, y un plazo cuyo período no terminó todavía espera.
 */
@Service
public class MedirResultados {

    private static final Logger log = LoggerFactory.getLogger(MedirResultados.class);
    static final List<Integer> PLAZOS = List.of(7, 14);

    private final RepositorioDePropuestas repositorio;
    private final FuenteDeCifrasDeMarca cifras;
    private final AgentesProperties propiedades;
    private final Bitacora bitacora;
    private final Clock reloj;
    private final ZoneId zona;

    public MedirResultados(RepositorioDePropuestas repositorio, FuenteDeCifrasDeMarca cifras,
                           AgentesProperties propiedades, Bitacora bitacora, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.cifras = cifras;
        this.propiedades = propiedades;
        this.bitacora = bitacora;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** @return cuántos resultados nuevos guardó */
    @Transactional
    public int medirVencidos() {
        LocalDate hoy = reloj.instant().atZone(zona).toLocalDate();
        int medidos = 0;
        for (PropuestaDeMejoraVista p : repositorio.hechas()) {
            if (p.hechaEn() == null) {
                continue;
            }
            LocalDate inicio = p.hechaEn().atZone(zona).toLocalDate();
            for (int plazo : PLAZOS) {
                boolean medido = p.resultados().stream().anyMatch(r -> r.plazoDias() == plazo);
                LocalDate fin = inicio.plusDays(plazo - 1L);
                if (medido || !hoy.isAfter(fin)) {
                    continue; // ya medido, o el período todavía no terminó
                }
                if (medir(p, plazo, inicio, fin, hoy)) {
                    medidos++;
                }
            }
        }
        if (medidos > 0) {
            log.info("agentes.medicion resultados={}", medidos);
        }
        return medidos;
    }

    private boolean medir(PropuestaDeMejoraVista p, int plazo, LocalDate inicio, LocalDate fin, LocalDate hoy) {
        var c = cifras.deMarca(p.marcaId(), inicio, fin);
        String objetivo = p.cifraObjetivo();
        BigDecimal despues = c.isPresent() && objetivo != null ? c.get().cifras().get(objetivo) : null;
        boolean muestra = c.isPresent() && propiedades.criterios().muestraSuficiente(
                c.get().cifras().get("visitasLanding"), c.get().cifras().get("registros"));
        var r = Medicion.evaluar(objetivo, p.lineaBaseValor(), despues, plazo, muestra, propiedades.criterios());
        boolean nuevo = repositorio.guardarResultado(java.util.UUID.randomUUID(), p.id(), plazo, hoy, r.veredicto(),
                r.valorAntes(), r.valorDespues(), r.mejoraPct(), reloj.instant());
        if (nuevo) {
            bitacora.mejoraResultado(p.id(), plazo, r.veredicto().name());
        }
        return nuevo;
    }
}
