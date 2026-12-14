package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * El descargador de imágenes contra un servidor local (spec 050, plan «IA»): las reglas de dirección son de
 * {@code ImagenSeguraTest}; aquí se prueba lo que pasa en la conexión: sin redirecciones, 5 MB, tiempo y bytes verificados.
 */
class DescargadorHttpsTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 9};

    private HttpServer servidor;
    private String base;
    private final AtomicInteger visitasAlDestino = new AtomicInteger();

    @BeforeEach
    void arrancar() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + servidor.getAddress().getPort();
        ruta("/jpeg", 200, "image/jpeg", JPEG);
        ruta("/png-con-cabecera-de-texto", 200, "text/html", PNG);
        ruta("/html-que-dice-ser-imagen", 200, "image/jpeg", "<html>no soy una imagen</html>".getBytes(StandardCharsets.UTF_8));
        ruta("/no-esta", 404, "image/jpeg", JPEG);
        servidor.createContext("/destino", ex -> {
            visitasAlDestino.incrementAndGet();
            responder(ex, 200, "image/jpeg", JPEG);
        });
        servidor.createContext("/redirige", ex -> {
            ex.getResponseHeaders().add("Location", base + "/destino");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        byte[] enorme = new byte[6 * 1024 * 1024];
        System.arraycopy(JPEG, 0, enorme, 0, JPEG.length);
        ruta("/enorme", 200, "image/jpeg", enorme);
        servidor.createContext("/lenta", ex -> {
            ex.sendResponseHeaders(200, 100);
            try (OutputStream salida = ex.getResponseBody()) {
                salida.write(JPEG);
                salida.flush();
                Thread.sleep(3_000);
                salida.write(new byte[93]);
            } catch (InterruptedException | IOException e) {
                // El cliente colgó: es lo que se espera.
            }
        });
        servidor.start();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private void ruta(String ruta, int estado, String tipo, byte[] cuerpo) {
        servidor.createContext(ruta, ex -> responder(ex, estado, tipo, cuerpo));
    }

    private static void responder(com.sun.net.httpserver.HttpExchange ex, int estado, String tipo, byte[] cuerpo) throws IOException {
        ex.getResponseHeaders().add("Content-Type", tipo);
        ex.sendResponseHeaders(estado, cuerpo.length);
        try (OutputStream salida = ex.getResponseBody()) {
            salida.write(cuerpo);
        } catch (IOException e) {
            // El cliente cortó al pasarse del tope.
        }
    }

    private DescargadorHttps descargador(Duration tiempo, int maximo) {
        return new DescargadorHttps(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
                url -> url.startsWith("http://127.0.0.1"), tiempo, maximo);
    }

    private DescargadorHttps descargador() {
        return descargador(Duration.ofSeconds(5), DescargadorHttps.MAXIMO_BYTES);
    }

    @Test
    @DisplayName("una imagen buena sale en base64, con el tipo que dicen sus bytes")
    void buena() {
        var imagen = descargador().descargar(base + "/jpeg");

        assertThat(imagen).isPresent();
        assertThat(imagen.get().tipo()).isEqualTo("image/jpeg");
        assertThat(Base64.getDecoder().decode(imagen.get().base64())).isEqualTo(JPEG);
    }

    @Test
    @DisplayName("el tipo sale de los bytes, no de la cabecera: un PNG con Content-Type de texto es PNG")
    void tipoPorBytes() {
        assertThat(descargador().descargar(base + "/png-con-cabecera-de-texto")).get()
                .satisfies(i -> assertThat(i.tipo()).isEqualTo("image/png"));
    }

    @Test
    @DisplayName("un HTML con cabecera de imagen no es una imagen")
    void htmlDisfrazado() {
        assertThat(descargador().descargar(base + "/html-que-dice-ser-imagen")).isEmpty();
    }

    @Test
    @DisplayName("no sigue las redirecciones: un 302 es un fallo y el destino nunca recibe la visita")
    void sinRedirecciones() {
        assertThat(descargador().descargar(base + "/redirige")).isEmpty();
        assertThat(visitasAlDestino.get()).isZero();
    }

    @Test
    @DisplayName("un 404 es un fallo")
    void noEsta() {
        assertThat(descargador().descargar(base + "/no-esta")).isEmpty();
    }

    @Test
    @DisplayName("más de 5 MB es un fallo")
    void demasiadoGrande() {
        assertThat(descargador().descargar(base + "/enorme")).isEmpty();
    }

    @Test
    @DisplayName("si el servidor tarda más del tiempo, es un fallo y no se queda esperando")
    void demasiadoLenta() {
        long inicio = System.nanoTime();

        assertThat(descargador(Duration.ofMillis(700), DescargadorHttps.MAXIMO_BYTES).descargar(base + "/lenta")).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("una dirección no permitida ni se intenta, y una nula tampoco")
    void noPermitida() {
        DescargadorHttps produccion = DescargadorHttps.deProduccion();

        assertThat(produccion.descargar(base + "/jpeg")).isEmpty();
        assertThat(produccion.descargar("https://127.0.0.1/imagen.jpg")).isEmpty();
        assertThat(produccion.descargar(null)).isEmpty();
    }

    @Test
    @DisplayName("el tope de tiempo cubre el cuerpo y libera el hilo: tras agotarse, la lectura se corta aunque el servidor siga")
    void liberaElHiloAlAgotarse() throws Exception {
        DescargadorHttps descargador = descargador(Duration.ofMillis(500), DescargadorHttps.MAXIMO_BYTES);

        assertThat(descargador.descargar(base + "/lenta")).isEmpty();

        // El servidor sigue durmiendo 3 s: si el hilo no se liberó, sigue ocupado.
        long limite = System.nanoTime() + Duration.ofMillis(1_200).toNanos();
        while (descargador.enVuelo() > 0 && System.nanoTime() < limite) Thread.sleep(25);
        assertThat(descargador.enVuelo()).isZero();
    }
}
