package com.renaser.crm.renaser_crm.archivosdechat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.infraestructura.ArchivosDeChatJdbc;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDelChat;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

/** Spec 053: los cuatro turnos de subida se devuelven siempre, y una subida que no avanza deja el suyo. */
class TurnosDeSubidaTest {

    static final byte[] FOTO = ArchivosDePrueba.jpeg(1200, 900, 3);
    static final UUID CHAT = Uuid7.nuevo();

    @TempDir Path carpeta;

    private Instant ahora = Instant.parse("2026-12-23T12:00:00Z");
    private final Clock reloj = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return ahora; }
    };
    private final ArchivosDeChatJdbc repositorio = mock(ArchivosDeChatJdbc.class);
    private final AlmacenDeArchivos almacen = mock(AlmacenDeArchivos.class);
    private final ArchivosDeChat archivos = new ArchivosDeChat(repositorio, almacen, mock(EnlacesDelChat.class), mock(BandejaConversacion.class),
            new ObjectMapper(), reloj, 200);

    private UUID subiendo(long bytes) {
        UUID id = Uuid7.nuevo();
        when(repositorio.buscar(id)).thenReturn(Optional.of(new ArchivoDeChat(id, CHAT, "clave", "image", false, "a.jpg", "image/jpeg", bytes, null, null,
                null, ArchivoDeChat.SUBIENDO, null, null, null, ahora, null)));
        when(repositorio.listo(any(), any(), any())).thenReturn(true);
        return id;
    }

    private void seSube() throws IOException {
        archivos.carpeta = carpeta;
        assertThat(archivos.subir(CHAT, subiendo(FOTO.length), new ByteArrayInputStream(FOTO))).isNotNull();
    }

    @Test
    @Timeout(10)
    @DisplayName("si no se puede crear el archivo temporal, el turno se devuelve: al arreglar el disco se vuelve a subir")
    void discoLleno() throws IOException {
        archivos.carpeta = carpeta.resolve("no-existe");
        for (int i = 0; i < 9; i++) {
            assertThatThrownBy(() -> archivos.subir(CHAT, subiendo(FOTO.length), new ByteArrayInputStream(FOTO))).isInstanceOf(IOException.class);
        }
        seSube();
    }

    @Test
    @Timeout(10)
    @DisplayName("si el almacén falla o el archivo llega cortado, también")
    void otrosFallos() throws IOException {
        archivos.carpeta = carpeta;
        for (int i = 0; i < 9; i++) {
            assertThatThrownBy(() -> archivos.subir(CHAT, subiendo(FOTO.length + 1), new ByteArrayInputStream(FOTO)))
                    .isInstanceOf(RechazoConCodigoException.class);
        }
        seSube();
        assertThat(carpeta).isEmptyDirectory();
    }

    @Test
    @Timeout(10)
    @DisplayName("una subida que gotea se corta; una lenta que avanza, no")
    void subidaQueNoAvanza() throws IOException {
        archivos.carpeta = carpeta;
        assertThatThrownBy(() -> archivos.subir(CHAT, subiendo(FOTO.length), goteo(1, 10))).isInstanceOfSatisfying(RechazoConCodigoException.class,
                e -> assertThat(e.getCodigo()).isEqualTo("subida_incompleta"));
        // A 2 KB por segundo tarda 100 segundos y termina.
        byte[] grande = java.util.Arrays.copyOf(FOTO, 200 * 1024);
        assertThat(archivos.subir(CHAT, subiendo(grande.length), goteo(grande, 2048, 1))).isNotNull();
    }

    @Test
    @Timeout(20)
    @DisplayName("a una trabada se le quita el turno, su archivo se puede volver a subir, y al despertar no guarda ni deja nada")
    void trabadas() throws Exception {
        archivos.carpeta = carpeta;
        var sigue = new CountDownLatch(1);
        var hilos = Executors.newFixedThreadPool(4);
        try {
            List<UUID> ids = List.of(subiendo(FOTO.length), subiendo(FOTO.length), subiendo(FOTO.length), subiendo(FOTO.length));
            List<Future<ArchivoDeChat>> trabadas = new ArrayList<>();
            for (UUID id : ids) {
                trabadas.add(hilos.submit(() -> archivos.subir(CHAT, id, trabado(sigue))));
            }
            while (archivos.turnos.availablePermits() > 0) Thread.sleep(5);
            seSube();
            assertThat(archivos.subir(CHAT, ids.getFirst(), new ByteArrayInputStream(FOTO))).isNotNull();
            assertThat(carpeta.toFile().list()).as("cada trabada conserva el suyo mientras espera").hasSize(4);
            sigue.countDown();
            for (var t : trabadas) {
                assertThatThrownBy(t::get).cause().isInstanceOfSatisfying(RechazoConCodigoException.class,
                        e -> assertThat(e.getCodigo()).isEqualTo("subida_incompleta"));
            }
            assertThat(carpeta).isEmptyDirectory();
            verify(almacen, times(2)).guardarDesde(any(), any(), any());
            assertThat(archivos.turnos.availablePermits()).as("ningún turno se devuelve dos veces").isEqualTo(4);
        } finally {
            sigue.countDown();
            hilos.shutdownNow();
        }
    }

    @Test
    @Timeout(20)
    @DisplayName("guardar puede tardar lo que haga falta: el turno solo se quita mientras se espera al navegador")
    void almacenLento() throws Exception {
        archivos.carpeta = carpeta;
        doAnswer(x -> {
            Thread.sleep(600);
            assertThat(archivos.turnos.availablePermits()).isEqualTo(3);
            return null;
        }).when(almacen).guardarDesde(any(), any(), any());
        seSube();
        assertThat(archivos.turnos.availablePermits()).isEqualTo(4);
    }

    /** Llegan 10 bytes, se calla, y el resto llega cuando se le deja. */
    private static InputStream trabado(CountDownLatch sigue) {
        var base = new ByteArrayInputStream(FOTO);
        return new InputStream() {
            @Override public int read() { throw new UnsupportedOperationException(); }

            @Override public int read(byte[] b, int en, int n) throws IOException {
                if (base.available() < FOTO.length) {
                    try {
                        sigue.await();
                    } catch (InterruptedException e) {
                        throw new IOException(e);
                    }
                    return base.read(b, en, n);
                }
                return base.read(b, en, 10);
            }
        };
    }

    private InputStream goteo(int cuanto, int segundos) {
        return goteo(FOTO, cuanto, segundos);
    }

    private InputStream goteo(byte[] datos, int cuanto, int segundos) {
        var base = new ByteArrayInputStream(datos);
        return new InputStream() {
            @Override public int read() { throw new UnsupportedOperationException(); }

            @Override public int read(byte[] b, int en, int n) {
                ahora = ahora.plusSeconds(segundos);
                return base.read(b, en, Math.min(n, cuanto));
            }
        };
    }
}
