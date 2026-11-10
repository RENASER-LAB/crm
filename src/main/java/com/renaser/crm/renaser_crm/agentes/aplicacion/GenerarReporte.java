package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoTarea;
import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pedir el reporte semanal de un evento (spec 028, regla 1). Solo deja la tarea en la cola: una tarea de IA tarda minutos y
 * la procesa {@link ProcesarTareas} en segundo plano.
 *
 * <ul>
 *   <li><b>Idempotente por clave</b> (alcance + semana): pedirlo dos veces devuelve la misma tarea. Si había quedado
 *       {@code FALLIDA} o {@code PAUSADA_POR_TOPE}, pedirlo de nuevo la reintenta.</li>
 *   <li>{@link #regenerar} deja la tarea en la cola para que salga una propuesta nueva dentro de la misma tarea.</li>
 *   <li>Si el gasto del mes ya pasó el tope, la tarea nace {@code PAUSADA_POR_TOPE} (regla 6).</li>
 * </ul>
 */
@Service
public class GenerarReporte {

    private final RepositorioDeAgentes repositorio;
    private final FuenteDeCifras cifras;
    private final FuenteDeCifrasDeMarca cifrasDeMarca;
    private final AgentesProperties propiedades;
    private final Bitacora bitacora;
    private final Clock reloj;
    private final ZoneId zona;

    public GenerarReporte(RepositorioDeAgentes repositorio, FuenteDeCifras cifras, FuenteDeCifrasDeMarca cifrasDeMarca,
                          AgentesProperties propiedades,
                          Bitacora bitacora, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.cifras = cifras;
        this.cifrasDeMarca = cifrasDeMarca;
        this.propiedades = propiedades;
        this.bitacora = bitacora;
        this.reloj = reloj;
        this.zona = zona;
    }

    /**
     * @param semana el lunes de la semana (lunes a domingo, hora de Lima)
     * @throws IllegalArgumentException     si {@code semana} no es lunes
     * @throws RecursoNoEncontradoException si el evento no existe
     */
    @Transactional
    public ReporteVista pedir(UUID eventoId, LocalDate semana, String actor) {
        validarSemana(semana);
        cifras.nombreDelEvento(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
        return encolar(Tarea.EVENTO, eventoId, semana, actor);
    }

    /**
     * El reporte semanal de una marca con propuestas (spec 032): mismas reglas que el de un evento (idempotente por marca y
     * semana, tope de gasto, reintento).
     *
     * @throws RecursoNoEncontradoException si la marca no existe
     */
    @Transactional
    public ReporteVista pedirDeMarca(UUID marcaId, LocalDate semana, String actor) {
        validarSemana(semana);
        cifrasDeMarca.marca(marcaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca " + marcaId));
        return encolar(Tarea.MARCA, marcaId, semana, actor);
    }

    private static void validarSemana(LocalDate semana) {
        if (semana == null || semana.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("La semana debe empezar un lunes (formato AAAA-MM-DD).");
        }
    }

    private ReporteVista encolar(String alcanceTipo, UUID alcanceId, LocalDate semana, String actor) {
        Instant ahora = reloj.instant();
        var existente = repositorio.tareaPorClave(alcanceTipo, alcanceId, semana);
        if (existente.isPresent()) {
            Tarea t = existente.get();
            if (t.estado().sePuedeReintentar() && repositorio.reencolar(t.id(), false, ahora)) {
                bitacora.tareaCreada(actor, t.id(), t.alcanceTipo(), t.alcanceId(), t.desde(), "REINTENTO");
            }
            return vista(t.id());
        }

        boolean pausada = repositorio.gastoDesde(ProcesarTareas.inicioDelMes(ahora, zona))
                .compareTo(propiedades.topeGastoMensualUsd()) >= 0;
        Tarea nueva = new Tarea(UUID.randomUUID(), alcanceTipo, alcanceId, semana, Tarea.domingoDe(semana),
                pausada ? EstadoTarea.PAUSADA_POR_TOPE : EstadoTarea.PENDIENTE,
                pausada ? ProcesarTareas.MOTIVO_TOPE_MENSUAL : null, 0, false, ahora, ahora);
        var creada = repositorio.crearTarea(nueva);
        if (creada.nueva()) {
            bitacora.tareaCreada(actor, nueva.id(), nueva.alcanceTipo(), nueva.alcanceId(), nueva.desde(), "NUEVA");
        }
        return vista(creada.tarea().id());
    }

    /**
     * Pide una propuesta nueva dentro de la misma tarea: la IA corre de nuevo aunque las cifras no hayan cambiado.
     *
     * @throws RecursoNoEncontradoException  si la tarea no existe
     * @throws OperacionNoPermitidaException si la tarea sigue en la cola o corriendo
     */
    @Transactional
    public ReporteVista regenerar(UUID tareaId, String actor) {
        Tarea t = repositorio.tarea(tareaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el reporte " + tareaId));
        if (t.estado().enProceso()) {
            throw new OperacionNoPermitidaException("El reporte ya está en la cola o en curso: espera a que termine.");
        }
        if (repositorio.reencolar(t.id(), true, reloj.instant())) {
            bitacora.tareaCreada(actor, t.id(), t.alcanceTipo(), t.alcanceId(), t.desde(), "REGENERAR");
        }
        return vista(t.id());
    }

    private ReporteVista vista(UUID id) {
        return repositorio.reporte(id).orElseThrow();
    }
}
