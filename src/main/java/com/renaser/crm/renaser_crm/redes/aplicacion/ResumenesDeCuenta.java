package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CuentaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Totales;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * Arma el resumen de una cuenta en un periodo: {@code buildDashboard} de {@code instagram.mjs}
 * (specs/006, FR-008 a FR-012). Las ocho lecturas van a la vez, como su {@code Promise.all}, en hilos
 * virtuales.
 *
 * <ul>
 *   <li>El periodo son los últimos 7, 14 o 30 días hasta ahora, y se compara con el anterior de la misma
 *       duración (FR-008). Son periodos móviles, como los de Meta.</li>
 *   <li>Si el periodo anterior falla, queda nulo y el resumen sigue: la pantalla solo pierde la
 *       variación.</li>
 *   <li>Ningún nulo pasa a ser cero (FR-012): lo que Meta no dio llega nulo a la pantalla.</li>
 * </ul>
 */
@Service
public class ResumenesDeCuenta {

    /** Los periodos de la pantalla (FR-008). */
    public static final Set<Integer> PERIODOS = Set.of(7, 14, 30);

    private final LectorInstagram lector;
    private final Clock reloj;

    public ResumenesDeCuenta(LectorInstagram lector, Clock reloj) {
        this.lector = lector;
        this.reloj = reloj;
    }

    /**
     * @throws IllegalArgumentException     si el igId no son dígitos o el periodo no es 7, 14 o 30 (400)
     * @throws RecursoNoEncontradoException si la clave no lee esa cuenta (404)
     * @throws FalloMeta                    si Meta falla en algo que no se puede omitir
     */
    public ResumenCuenta resumen(String igId, int dias) {
        validar(igId, dias);
        CuentaInstagram cuenta = lector.cuentas().stream().filter(c -> igId.equals(c.igId())).findFirst()
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "Esa cuenta de Instagram no está entre las que puede leer la clave."));

        Instant hasta = reloj.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant desde = hasta.minus(Duration.ofDays(dias));
        Instant desdeAnterior = desde.minus(Duration.ofDays(dias));

        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            var perfil = hilos.submit(() -> lector.perfil(igId));
            var totales = hilos.submit(() -> lector.totales(igId, desde, hasta));
            Future<Totales> anterior = hilos.submit(() -> anteriorOmitible(igId, desdeAnterior, desde));
            var formatos = hilos.submit(() -> lector.alcancePorFormato(igId, desde, hasta));
            var serie = hilos.submit(() -> lector.serieAlcance(igId, desde, hasta));
            var crecimiento = hilos.submit(() -> lector.crecimientoSeguidores(igId, desde, hasta));
            var publicaciones = hilos.submit(() -> lector.publicaciones(igId));
            var conversaciones = hilos.submit(() -> lector.conversaciones(cuenta.paginaId(), desde));

            var p = esperar(perfil);
            return new ResumenCuenta(
                    reloj.instant(), false, null,
                    new ResumenCuenta.Periodo(dias, desde, hasta),
                    new ResumenCuenta.Cuenta(igId, cuenta.paginaId(), cuenta.paginaNombre(), p.usuario(), p.nombre(),
                            p.seguidores(), p.publicaciones(), p.foto()),
                    esperar(totales), esperar(anterior), esperar(crecimiento).orElse(null), esperar(serie),
                    esperar(formatos), esperar(publicaciones), esperar(conversaciones));
        }
    }

    public static void validar(String igId, int dias) {
        if (igId == null || !igId.matches("\\d+")) {
            throw new IllegalArgumentException("El igId de la cuenta tiene que ser solo dígitos.");
        }
        if (!PERIODOS.contains(dias)) {
            throw new IllegalArgumentException("El periodo tiene que ser de 7, 14 o 30 días.");
        }
    }

    /** {@code totals(...).catch(() => null)} de {@code instagram.mjs}: sin periodo anterior no hay variación. */
    private Totales anteriorOmitible(String igId, Instant desde, Instant hasta) {
        try {
            return lector.totales(igId, desde, hasta);
        } catch (FalloMeta e) {
            return null;
        }
    }

    private static <T> T esperar(Future<T> futuro) {
        try {
            return futuro.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura de Instagram.");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw new FalloMeta.NoDisponible("No se pudo leer de Instagram.");
        }
    }
}
