package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Informe;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Sha256;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pide el informe de una marca y una semana (spec 043, FR-17). <b>Idempotente por marca y semana</b>: pedirlo otra vez devuelve el mismo; «Regenerar»
 * agrega uno nuevo. Solo deja el informe en la cola: el modelo no se llama aquí, y las cifras se arman al procesarlo. Regenerar con el coach apagado da 409.
 */
@Service
public class GenerarInforme {

    static final String MOTIVO_TOPE = "Se pasó el tope diario de gasto del coach. Se retoma mañana.";
    private final RepositorioDelCoach repositorio;
    private final CoachProperties propiedades;
    private final Clock reloj;
    private final ZoneId zona;

    GenerarInforme(RepositorioDelCoach repositorio, CoachProperties propiedades, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.propiedades = propiedades;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** @param semana el lunes de la semana (lunes a domingo, hora de Lima) */
    @Transactional
    public Informe pedir(UUID marcaId, LocalDate semana, boolean regenerar) {
        if (semana == null || semana.getDayOfWeek() != DayOfWeek.MONDAY) throw new IllegalArgumentException("La semana debe empezar un lunes (formato AAAA-MM-DD).");
        var existente = repositorio.informeDeLaSemana(marcaId, semana);
        if (existente.isPresent() && !regenerar) return existente.get();
        Instant ahora = reloj.instant();
        boolean pausado = repositorio.gastoDesde(ahora.atZone(zona).toLocalDate().atStartOfDay(zona).toInstant()).compareTo(propiedades.topeDiarioUsd()) >= 0;
        String huella = Sha256.sha256("pendiente|" + marcaId + "|" + semana + (regenerar ? "|" + UUID.randomUUID() : ""));
        var nuevo = new Informe(Uuid7.nuevo(reloj), marcaId, semana, semana.plusDays(6), pausado ? Informe.Estado.PAUSADO_POR_TOPE : Informe.Estado.PENDIENTE,
                pausado ? MOTIVO_TOPE : null, "{}", huella, null, null, null, null, null, null, ahora, ahora, List.of());
        if (!repositorio.insertarInforme(nuevo)) return repositorio.informeDeLaSemana(marcaId, semana).orElseThrow();
        return repositorio.informe(nuevo.id()).orElseThrow();
    }

    /** «Regenerar» desde la consola: otro informe de la misma semana. 409 si el coach está apagado o el anterior sigue en curso. */
    @Transactional
    public Informe regenerar(UUID informeId) {
        Informe i = repositorio.informe(informeId).orElseThrow(() -> new RecursoNoEncontradoException("No existe ese informe."));
        if (!propiedades.habilitado() || !repositorio.interruptores(i.marcaId()).informe()) {
            throw new RechazoConCodigoException(409, "coach_apagado", "El informe del coach está apagado para esta marca: no se gasta ni se llama al modelo.");
        }
        if (i.estado() == Informe.Estado.PENDIENTE || i.estado() == Informe.Estado.EN_CURSO) {
            throw new RechazoConCodigoException(409, "informe_en_curso", "El informe ya está en la cola o en curso: espera a que termine.");
        }
        return pedir(i.marcaId(), i.desde(), true);
    }
}
