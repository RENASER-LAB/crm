package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.DescargadorDeImagenes;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.FormatoDeImagen;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.UrlDeImagenPermitida;

/**
 * El único descargador de imágenes del módulo (spec 050, plan «IA»), y el único sitio de {@code redes} fuera de los clientes de
 * las redes que abre una conexión HTTP. Solo hace {@code GET}.
 *
 * <ul>
 *   <li>Solo a las direcciones de {@link UrlDeImagenPermitida}: HTTPS y un subdominio de {@code fbcdn.net} o de
 *       {@code cdninstagram.com}.</li>
 *   <li><b>Sin redirecciones</b>: un 3xx es un fallo, no se sigue.</li>
 *   <li>10 segundos en total, conexión y lectura incluidas; hasta 5 MB.</li>
 *   <li>Solo si los <b>bytes</b> son JPEG, PNG o WebP: la cabecera {@code Content-Type} no cuenta.</li>
 *   <li>Nunca lleva la clave de Meta ni ninguna cabecera de la persona, y nunca registra la dirección (va firmada): solo el
 *       motivo.</li>
 * </ul>
 */
public class DescargadorHttps implements DescargadorDeImagenes {

    private static final Logger log = LoggerFactory.getLogger(DescargadorHttps.class);

    public static final int MAXIMO_BYTES = 5 * 1024 * 1024;
    public static final Duration TIEMPO = Duration.ofSeconds(10);

    /** Hilos virtuales: una lectura bloqueada no cuesta nada ni deja ocupado el pool de todos. */
    private static final Executor HILOS = Executors.newVirtualThreadPerTaskExecutor();

    private final HttpClient cliente;
    private final Predicate<String> permitida;
    private final Duration tiempo;
    private final int maximo;
    private final java.util.concurrent.atomic.AtomicInteger enVuelo = new java.util.concurrent.atomic.AtomicInteger();

    /** Cuántas descargas tienen todavía un hilo ocupado: tras un tiempo agotado tiene que volver a 0. */
    int enVuelo() {
        return enVuelo.get();
    }

    /** Con las reglas de producción. */
    public static DescargadorHttps deProduccion() {
        return new DescargadorHttps(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(TIEMPO).build(), UrlDeImagenPermitida::vale, TIEMPO, MAXIMO_BYTES);
    }

    /** Para las pruebas, que van a un servidor local: otra regla de dirección, otro tiempo y otro tope. */
    DescargadorHttps(HttpClient cliente, Predicate<String> permitida, Duration tiempo, int maximo) {
        this.cliente = cliente;
        this.permitida = permitida;
        this.tiempo = tiempo;
        this.maximo = maximo;
    }

    /** Lo que una descarga necesita para que el tiempo agotado la corte: el flujo abierto, que se cierra desde afuera. */
    private static final class Intento {
        private volatile boolean cancelado;
        private volatile InputStream cuerpo;

        void cancelar() {
            cancelado = true;
            cerrar(cuerpo);
        }
    }

    private static void cerrar(InputStream flujo) {
        if (flujo == null) return;
        try {
            flujo.close();
        } catch (IOException e) {
            // Ya estaba cerrado o roto: lo que se quería es que el hilo suelte la lectura.
        }
    }

    @Override
    public Optional<ImagenDescargada> descargar(String url) {
        if (url == null || !permitida.test(url)) {
            log.info("redes.analisis imagen no descargada: dirección no permitida");
            return Optional.empty();
        }
        Intento intento = new Intento();
        try {
            return CompletableFuture.supplyAsync(() -> traer(url, intento), HILOS)
                    .orTimeout(tiempo.toMillis(), TimeUnit.MILLISECONDS).get();
        } catch (ExecutionException e) {
            // Si fue el tiempo, el hilo sigue leyendo: se le cierra el flujo para que lo suelte.
            intento.cancelar();
            log.info("redes.analisis imagen no descargada ({})", e.getCause() == null ? "error" : e.getCause().getClass().getSimpleName());
        } catch (InterruptedException e) {
            intento.cancelar();
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }

    private Optional<ImagenDescargada> traer(String url, Intento intento) {
        enVuelo.incrementAndGet();
        try {
            return traerSinContar(url, intento);
        } finally {
            enVuelo.decrementAndGet();
        }
    }

    private Optional<ImagenDescargada> traerSinContar(String url, Intento intento) {
        HttpRequest pedido = HttpRequest.newBuilder(URI.create(url.strip())).GET().timeout(tiempo).build();
        try {
            HttpResponse<InputStream> respuesta = cliente.send(pedido, HttpResponse.BodyHandlers.ofInputStream());
            intento.cuerpo = respuesta.body();
            try (InputStream cuerpo = respuesta.body()) {
                // El tiempo se agotó mientras llegaban las cabeceras: nadie espera esta respuesta.
                if (intento.cancelado) return Optional.empty();
                if (respuesta.statusCode() != 200) {
                    log.info("redes.analisis imagen no descargada: respuesta {}", respuesta.statusCode());
                    return Optional.empty();
                }
                long declarado = respuesta.headers().firstValueAsLong("Content-Length").orElse(-1);
                if (declarado > maximo) {
                    log.info("redes.analisis imagen no descargada: más de {} bytes", maximo);
                    return Optional.empty();
                }
                // Un byte de más para saber si se pasó del tope sin traerse todo.
                byte[] bytes = cuerpo.readNBytes(maximo + 1);
                if (bytes.length > maximo) {
                    log.info("redes.analisis imagen no descargada: más de {} bytes", maximo);
                    return Optional.empty();
                }
                Optional<String> tipo = FormatoDeImagen.detectar(bytes);
                if (tipo.isEmpty()) {
                    log.info("redes.analisis imagen no descargada: no es JPEG, PNG ni WebP");
                    return Optional.empty();
                }
                return Optional.of(new ImagenDescargada(tipo.get(), Base64.getEncoder().encodeToString(bytes)));
            }
        } catch (IOException e) {
            log.info("redes.analisis imagen no descargada ({})", e.getClass().getSimpleName());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
