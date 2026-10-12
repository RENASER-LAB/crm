package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CuentaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.EstadoClave;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedes;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedesRepository;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Lo que la sección pide a Meta, guardado 10 minutos en memoria, y la última respuesta buena en
 * {@code redes_copia} por si Meta falla (specs/006, research R3; FR-013).
 *
 * <ul>
 *   <li>Un solo cálculo por clave: si dos peticiones piden lo mismo a la vez, la segunda espera a la
 *       primera, y a Meta se le pregunta una vez.</li>
 *   <li>{@code actualizar} olvida lo guardado en memoria y pregunta de nuevo.</li>
 *   <li>Un fallo no se guarda en memoria: la siguiente petición vuelve a intentarlo.</li>
 *   <li>Si Meta falla ({@link FalloMeta}) y hay copia, se devuelve la copia, marcada como tal, con su
 *       fecha y el motivo; sin copia, el fallo sigue. Los demás errores (una cuenta ajena, un periodo
 *       raro) no tienen copia que valga.</li>
 * </ul>
 *
 * <p>La aplicación corre en una sola instancia, así que un mapa en memoria basta y no añade
 * dependencias.
 */
@Service
public class CacheRedes {

    private static final Logger log = LoggerFactory.getLogger(CacheRedes.class);

    /** FR-013. */
    public static final Duration VIDA = Duration.ofMinutes(10);
    public static final String CUENTAS = "cuentas";
    private static final String ESTADO = "estado";

    /** Las cuentas que lee la clave, con la marca de copia como el resumen. */
    public record CuentasLeidas(List<CuentaInstagram> cuentas, Instant generadoEn, boolean copia, String copiaMotivo) {

        CuentasLeidas comoCopia(String motivo) {
            return new CuentasLeidas(cuentas, generadoEn, true, motivo);
        }
    }

    private record Entrada(Instant creada, CompletableFuture<Object> valor) {
    }

    private final ResumenesDeCuenta resumenes;
    private final LectorInstagram lector;
    private final CopiaRedesRepository copias;
    private final ObjectMapper json;
    private final Clock reloj;
    private final Map<String, Entrada> memoria = new ConcurrentHashMap<>();

    public CacheRedes(ResumenesDeCuenta resumenes, LectorInstagram lector, CopiaRedesRepository copias,
                      ObjectMapper json, Clock reloj) {
        this.resumenes = resumenes;
        this.lector = lector;
        this.copias = copias;
        this.json = json;
        this.reloj = reloj;
    }

    public CuentasLeidas cuentas(boolean actualizar) {
        return obtener(CUENTAS, actualizar, CuentasLeidas.class, CuentasLeidas::comoCopia,
                () -> new CuentasLeidas(lector.cuentas(), reloj.instant(), false, null));
    }

    /** El estado de la clave: en memoria, sin copia guardada (de nada sirve un estado viejo). */
    public EstadoClave estado(boolean actualizar) {
        return obtener(ESTADO, actualizar, EstadoClave.class, null, lector::estadoClave);
    }

    public ResumenCuenta resumen(String igId, int dias, boolean actualizar) {
        ResumenesDeCuenta.validar(igId, dias);
        return obtener("resumen:" + igId + ":" + dias, actualizar, ResumenCuenta.class, ResumenCuenta::comoCopia,
                () -> resumenes.resumen(igId, dias));
    }

    /** Olvida todo lo guardado en memoria (la copia de la base sigue). Para las pruebas de integración. */
    public void olvidar() {
        memoria.clear();
    }

    // ------------------------------------------------------------------ el mecanismo

    /**
     * @param comoCopia cómo marcar la copia guardada; {@code null}, sin copia
     */
    private <T> T obtener(String clave, boolean actualizar, Class<T> tipo, BiFunction<T, String, T> comoCopia,
                          Supplier<T> calcular) {
        if (actualizar) memoria.remove(clave);

        Instant ahora = reloj.instant();
        Entrada nueva = new Entrada(ahora, new CompletableFuture<>());
        Entrada entrada = memoria.compute(clave, (k, actual) -> vigente(actual, ahora) ? actual : nueva);

        if (entrada == nueva) {
            try {
                T valor = calcular.get();
                if (comoCopia != null) guardarCopia(clave, valor);
                nueva.valor().complete(valor);
            } catch (RuntimeException e) {
                memoria.remove(clave, nueva);
                nueva.valor().completeExceptionally(e);
            }
        }

        try {
            return tipo.cast(entrada.valor().get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura de Instagram.");
        } catch (ExecutionException | CompletionException e) {
            RuntimeException causa = e.getCause() instanceof RuntimeException r ? r
                    : new FalloMeta.NoDisponible("No se pudo leer de Instagram.");
            if (causa instanceof FalloMeta fallo && comoCopia != null) {
                T copia = leerCopia(clave, tipo);
                if (copia != null) return comoCopia.apply(copia, fallo.getMessage());
            }
            throw causa;
        }
    }

    /** Una entrada vale si aún se está calculando o si se terminó bien hace menos de 10 minutos. */
    private static boolean vigente(Entrada entrada, Instant ahora) {
        if (entrada == null) return false;
        if (!entrada.valor().isDone()) return true;
        return !entrada.valor().isCompletedExceptionally()
                && Duration.between(entrada.creada(), ahora).compareTo(VIDA) < 0;
    }

    private void guardarCopia(String clave, Object valor) {
        try {
            copias.save(new CopiaRedes(clave, json.writeValueAsString(valor), reloj.instant()));
        } catch (RuntimeException e) {
            // Sin copia la sección sigue funcionando: solo no tendrá respaldo si Meta falla después.
            log.warn("redes: no se pudo guardar la copia de {}: {}", clave, e.getClass().getSimpleName());
        }
    }

    private <T> T leerCopia(String clave, Class<T> tipo) {
        return copias.findById(clave).map(c -> {
            try {
                return json.readValue(c.getDatos(), tipo);
            } catch (JacksonException e) {
                log.warn("redes: la copia de {} no se pudo leer", clave);
                return null;
            }
        }).orElse(null);
    }
}
