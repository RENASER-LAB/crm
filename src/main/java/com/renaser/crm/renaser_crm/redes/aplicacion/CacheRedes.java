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
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CuentaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.EstadoClave;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalle;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalleRepository;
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
 *
 * <p>Desde la 008 (research R8) guarda también las fichas, las páginas de Facebook y sus resúmenes, sin
 * cambiar lo de la 006:
 * <ul>
 *   <li>la copia de cada clave va a su tabla, y lo decide un solo método ({@link #tablaDe}): {@code cuentas}
 *       y {@code resumen:<igId>:<días>} a {@code redes_copia}; las demás a {@code redes_copia_detalle};</li>
 *   <li>una ficha o un resumen de página con alguna cifra en {@code FALLO_META} no pisa la copia que ya hay:
 *       solo se guarda si no había ninguna;</li>
 *   <li>con muchas más claves, al empezar un cálculo nuevo se quitan de la memoria las entradas caducadas.</li>
 * </ul>
 */
@Service
public class CacheRedes {

    private static final Logger log = LoggerFactory.getLogger(CacheRedes.class);

    /** FR-013. */
    public static final Duration VIDA = Duration.ofMinutes(10);
    public static final String CUENTAS = "cuentas";
    private static final String ESTADO = "estado";
    /** Las claves de la 006 que van a {@code redes_copia}: {@code resumen:<igId>:<días>}, con el igId en dígitos. */
    private static final Pattern RESUMEN_DE_CUENTA = Pattern.compile("resumen:\\d+:\\d+");

    /** La tabla donde va la copia de una clave (research R8). */
    enum Tabla { REDES_COPIA, REDES_COPIA_DETALLE }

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
    private final CopiaDetalleRepository copiasDetalle;
    private final ObjectMapper json;
    private final Clock reloj;
    private final Map<String, Entrada> memoria = new ConcurrentHashMap<>();

    public CacheRedes(ResumenesDeCuenta resumenes, LectorInstagram lector, CopiaRedesRepository copias,
                      CopiaDetalleRepository copiasDetalle, ObjectMapper json, Clock reloj) {
        this.resumenes = resumenes;
        this.lector = lector;
        this.copias = copias;
        this.copiasDetalle = copiasDetalle;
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

    /**
     * La ficha de una publicación (specs/008, FR-007), con su clave {@code ficha:ig:<mediaId>} o
     * {@code ficha:fb:<postId>}. Si Meta falla y hay copia, la copia marcada; una ficha con alguna cifra
     * caída no pisa la copia que ya hay. {@link PublicacionNoExiste} no es un fallo de Meta: sube sin copia.
     */
    public <F extends FichaPublicacion> F ficha(String clave, boolean actualizar, Class<F> tipo, Supplier<F> calcular) {
        if (!clave.startsWith("ficha:ig:") && !clave.startsWith("ficha:fb:")) {
            throw new IllegalArgumentException("La clave de una ficha empieza por ficha:ig: o ficha:fb:.");
        }
        return obtener(clave, actualizar, tipo, (ficha, motivo) -> tipo.cast(ficha.comoCopia(motivo)), calcular);
    }

    /** Olvida todo lo guardado en memoria (la copia de la base sigue). Para las pruebas de integración. */
    public void olvidar() {
        memoria.clear();
    }

    /** Cuántas entradas hay en memoria. Para las pruebas de la limpieza. */
    int enMemoria() {
        return memoria.size();
    }

    /**
     * Dónde va la copia de una clave: las de la 006 ({@code cuentas} y {@code resumen:<igId>:<días>}) a
     * {@code redes_copia}, cuyo CHECK no admite otras; todas las demás, también {@code resumen:fb:…}, a
     * {@code redes_copia_detalle} (V26).
     */
    static Tabla tablaDe(String clave) {
        return CUENTAS.equals(clave) || RESUMEN_DE_CUENTA.matcher(clave).matches() ? Tabla.REDES_COPIA
                : Tabla.REDES_COPIA_DETALLE;
    }

    // ------------------------------------------------------------------ el mecanismo

    /**
     * El mecanismo de toda la caché; los servicios de la 008 del mismo paquete lo usan con sus claves.
     *
     * @param comoCopia cómo marcar la copia guardada; {@code null}, sin copia
     */
    <T> T obtener(String clave, boolean actualizar, Class<T> tipo, BiFunction<T, String, T> comoCopia,
                  Supplier<T> calcular) {
        if (actualizar) memoria.remove(clave);

        Instant ahora = reloj.instant();
        Entrada nueva = new Entrada(ahora, new CompletableFuture<>());
        Entrada entrada = memoria.compute(clave, (k, actual) -> vigente(actual, ahora) ? actual : nueva);

        if (entrada == nueva) {
            limpiarCaducadas(ahora);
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

    /** Quita las entradas terminadas que ya no valen; las que se están calculando se quedan. */
    private void limpiarCaducadas(Instant ahora) {
        memoria.entrySet().removeIf(e -> e.getValue().valor().isDone() && !vigente(e.getValue(), ahora));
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
            Tabla tabla = tablaDe(clave);
            if (aMedias(valor)
                    && (tabla == Tabla.REDES_COPIA ? copias.existsById(clave) : copiasDetalle.existsById(clave))) {
                // Una ficha o un resumen de página a medias no pisa la copia que ya hay (research R8).
                log.info("redes: {} tiene cifras caídas; se queda la copia anterior", clave);
                return;
            }
            String datos = json.writeValueAsString(valor);
            if (tabla == Tabla.REDES_COPIA) {
                copias.save(new CopiaRedes(clave, datos, reloj.instant()));
            } else {
                copiasDetalle.save(new CopiaDetalle(clave, datos, reloj.instant()));
            }
        } catch (RuntimeException e) {
            // Sin copia la sección sigue funcionando: solo no tendrá respaldo si Meta falla después.
            log.warn("redes: no se pudo guardar la copia de {}: {}", clave, e.getClass().getSimpleName());
        }
    }

    /**
     * Si lo leído quedó a medias: alguna cifra en {@code FALLO_META} porque un grupo de Meta falló. Vale para las
     * fichas y para el resumen de una página (decisión del dueño del 13/10); el resumen de la 006 no cambia.
     */
    private static boolean aMedias(Object valor) {
        return switch (valor) {
            case FichaPublicacion ficha -> ficha.tieneFalloMeta();
            case ResumenPagina resumen -> resumen.tieneFalloMeta();
            case null, default -> false;
        };
    }

    private <T> T leerCopia(String clave, Class<T> tipo) {
        String datos = tablaDe(clave) == Tabla.REDES_COPIA
                ? copias.findById(clave).map(CopiaRedes::getDatos).orElse(null)
                : copiasDetalle.findById(clave).map(CopiaDetalle::getDatos).orElse(null);
        if (datos == null) return null;
        try {
            return json.readValue(datos, tipo);
        } catch (JacksonException e) {
            log.warn("redes: la copia de {} no se pudo leer", clave);
            return null;
        }
    }
}
