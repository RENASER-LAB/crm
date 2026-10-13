package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok.PerfilLeido;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok.VideosLeidos;
import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVueltaTest.RelojAMano;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion.PermisosCifrados;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideoRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideoRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;

/**
 * La caché de TikTok (specs/007, T037, research R7) con un reloj a mano: 10 minutos, un cálculo a la vez,
 * {@code actualizar}, un fallo que no se guarda, y la copia desde la última foto. Todo inventado.
 */
class CacheTiktokTest {

    private static final String OPEN_ID = "open-id-de-prueba";
    private static final LocalDate AYER = LocalDate.parse("2026-10-12");

    private final RelojAMano reloj = new RelojAMano();
    private final ConexionesTiktok conexiones = mock(ConexionesTiktok.class);
    private final TiktokConexionRepository repositorio = mock(TiktokConexionRepository.class);
    private final TiktokFotoCuentaRepository fotosCuenta = mock(TiktokFotoCuentaRepository.class);
    private final TiktokFotoVideoRepository fotosVideo = mock(TiktokFotoVideoRepository.class);
    private final TiktokVideoRepository videos = mock(TiktokVideoRepository.class);
    private final CacheTiktok cache = new CacheTiktok(conexiones, repositorio, fotosCuenta, fotosVideo, videos, reloj);

    private final TiktokConexion conexion = conexion(OPEN_ID);
    private final PerfilTiktok perfil = new PerfilTiktok(OPEN_ID, "cuenta_prueba", "Cuenta de Prueba",
            "data:image/svg+xml,x", 1_000L, 50L, 9_000L, 30L);
    private final TiktokFotoCuenta fotoDeAyer = new TiktokFotoCuenta(OPEN_ID, AYER, 990L, null, 8_900L, 29L,
            "cuenta_prueba", "Cuenta de Prueba", Instant.parse("2026-10-12T11:00:00Z"));

    private TiktokConexion conexion(String openId) {
        Instant t = reloj.instant();
        return new TiktokConexion(Uuid7.nuevo(), openId, "user.info.basic",
                new PermisosCifrados("v1:a", t, "v1:r", t), "consola:Ana", t);
    }

    @Test
    @DisplayName("10 minutos en memoria: a TikTok se le pregunta una vez, y otra vez cuando caduca")
    void diezMinutos() {
        when(conexiones.activa()).thenReturn(conexion);
        when(conexiones.leerPerfil()).thenReturn(perfil);

        PerfilLeido leido = cache.perfil(false);
        reloj.avanzar(Duration.ofMinutes(9));
        cache.perfil(false);
        verify(conexiones, times(1)).leerPerfil();

        reloj.avanzar(Duration.ofMinutes(1));
        cache.perfil(false);
        verify(conexiones, times(2)).leerPerfil();

        assertThat(leido.copia()).isFalse();
        assertThat(leido.openId()).isEqualTo(OPEN_ID);
        assertThat(leido.dia()).isEqualTo(LocalDate.parse("2026-10-13"));
        assertThat(leido.perfil()).isEqualTo(perfil);
    }

    @Test
    @DisplayName("actualizar olvida lo guardado y pregunta de nuevo")
    void actualizar() {
        when(conexiones.activa()).thenReturn(conexion);
        when(conexiones.leerPerfil()).thenReturn(perfil);

        cache.perfil(false);
        cache.perfil(true);

        verify(conexiones, times(2)).leerPerfil();
    }

    @Test
    @DisplayName("otra conexión es otra clave: lo de la cuenta anterior no se sirve")
    void otraConexion() {
        when(conexiones.activa()).thenReturn(conexion, conexion("otro-open-id"));
        when(conexiones.leerPerfil()).thenReturn(perfil);

        cache.perfil(false);
        cache.perfil(false);

        verify(conexiones, times(2)).leerPerfil();
    }

    @Test
    @DisplayName("dos peticiones a la vez: un solo cálculo")
    void unSoloCalculo() throws Exception {
        when(conexiones.activa()).thenReturn(conexion);
        CountDownLatch dentro = new CountDownLatch(1);
        CountDownLatch soltar = new CountDownLatch(1);
        AtomicInteger llamadas = new AtomicInteger();
        when(conexiones.leerPerfil()).thenAnswer(_ -> {
            llamadas.incrementAndGet();
            dentro.countDown();
            soltar.await(5, TimeUnit.SECONDS);
            return perfil;
        });

        try (ExecutorService hilos = Executors.newFixedThreadPool(2)) {
            Future<PerfilLeido> uno = hilos.submit(() -> cache.perfil(false));
            assertThat(dentro.await(5, TimeUnit.SECONDS)).isTrue();
            Future<PerfilLeido> dos = hilos.submit(() -> cache.perfil(false));
            Thread.sleep(100);
            soltar.countDown();

            assertThat(uno.get(5, TimeUnit.SECONDS).perfil()).isEqualTo(perfil);
            assertThat(dos.get(5, TimeUnit.SECONDS).perfil()).isEqualTo(perfil);
        }
        assertThat(llamadas).hasValue(1);
    }

    @Test
    @DisplayName("un fallo no se guarda: sin foto sube, y la siguiente petición vuelve a preguntar")
    void unFalloNoSeGuarda() {
        when(conexiones.activa()).thenReturn(conexion);
        when(repositorio.findByVigenteTrue()).thenReturn(Optional.of(conexion));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaDesc(OPEN_ID)).thenReturn(Optional.empty());
        when(conexiones.leerPerfil()).thenThrow(new FalloTiktok.NoDisponible("TikTok no respondió."))
                .thenReturn(perfil);

        assertThatThrownBy(() -> cache.perfil(false)).isInstanceOf(FalloTiktok.NoDisponible.class);
        assertThat(cache.perfil(false).perfil()).isEqualTo(perfil);
        assertThat(cache.enMemoria()).isEqualTo(1);
    }

    @Test
    @DisplayName("TikTok falla: la última foto, marcada copia, con su día, su hora y el motivo; sin foto de perfil, sin inventar")
    void copiaDelPerfil() {
        when(conexiones.activa()).thenReturn(conexion);
        when(repositorio.findByVigenteTrue()).thenReturn(Optional.of(conexion));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaDesc(OPEN_ID)).thenReturn(Optional.of(fotoDeAyer));
        when(conexiones.leerPerfil()).thenThrow(new FalloTiktok.LimiteDeLlamadas(null));

        PerfilLeido copia = cache.perfil(false);

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).contains("limitó");
        assertThat(copia.dia()).isEqualTo(AYER);
        assertThat(copia.generadoEn()).isEqualTo(fotoDeAyer.getTomadaEn());
        assertThat(copia.perfil().foto()).isNull();
        assertThat(copia.perfil().seguidores()).isEqualTo(990L);
        assertThat(copia.perfil().seguidos()).as("no estaba en la foto: nulo, no 0").isNull();
        assertThat(copia.perfil().usuario()).isEqualTo("cuenta_prueba");
    }

    @Test
    @DisplayName("sin conexión vigente: la copia sale de la última que se conectó (las fotos se conservan)")
    void copiaSinConexion() {
        when(conexiones.activa()).thenThrow(new FalloTiktok.SinConexion());
        when(repositorio.findByVigenteTrue()).thenReturn(Optional.empty());
        when(repositorio.findFirstByOrderByConectadaEnDesc()).thenReturn(Optional.of(conexion));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaDesc(OPEN_ID)).thenReturn(Optional.of(fotoDeAyer));

        PerfilLeido copia = cache.perfil(false);

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("No hay ninguna cuenta de TikTok conectada.");
        verify(conexiones, never()).leerPerfil();
    }

    @Test
    @DisplayName("para reconectar y sin ninguna foto: el fallo sigue")
    void reconectarSinFoto() {
        when(conexiones.activa()).thenThrow(new FalloTiktok.Reconectar("Hay que reconectar."));
        when(repositorio.findByVigenteTrue()).thenReturn(Optional.of(conexion));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaDesc(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> cache.perfil(false)).isInstanceOf(FalloTiktok.Reconectar.class)
                .hasMessage("Hay que reconectar.");
        assertThatThrownBy(() -> cache.videos(false)).isInstanceOf(FalloTiktok.Reconectar.class);
    }

    @Test
    @DisplayName("sin la app no hay copia que valga: SinApp sube sin mirar las fotos")
    void sinApp() {
        when(conexiones.activa()).thenThrow(new FalloTiktok.SinApp());

        assertThatThrownBy(() -> cache.perfil(false)).isInstanceOf(FalloTiktok.SinApp.class);
        assertThatThrownBy(() -> cache.videos(false)).isInstanceOf(FalloTiktok.SinApp.class);
        verify(fotosCuenta, never()).findFirstByOpenIdOrderByDiaDesc(any());
    }

    @Test
    @DisplayName("los vídeos en vivo, 10 minutos en memoria")
    void videosEnVivo() {
        VideoTiktok v = new VideoTiktok("v1", Instant.parse("2026-10-11T14:00:00Z"), "Un vídeo", 30, "https://tiktok.example/v1",
                "data:image/svg+xml,x", 100L, 10L, 1L, 2L);
        when(conexiones.activa()).thenReturn(conexion);
        when(conexiones.leerVideos()).thenReturn(List.of(v));

        VideosLeidos leidos = cache.videos(false);
        cache.videos(false);

        verify(conexiones, times(1)).leerVideos();
        assertThat(leidos.videos()).containsExactly(v);
        assertThat(leidos.copia()).isFalse();
    }

    @Test
    @DisplayName("la copia de los vídeos: los de la última foto, sin portada, de más nuevo a más viejo, con los nulos nulos")
    void copiaDeVideos() {
        when(conexiones.activa()).thenReturn(conexion);
        when(conexiones.leerVideos()).thenThrow(new FalloTiktok.NoDisponible("TikTok no respondió."));
        when(repositorio.findByVigenteTrue()).thenReturn(Optional.of(conexion));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaDesc(OPEN_ID)).thenReturn(Optional.of(fotoDeAyer));
        Instant t = fotoDeAyer.getTomadaEn();
        when(fotosVideo.findByOpenIdAndDia(OPEN_ID, AYER)).thenReturn(List.of(
                new TiktokFotoVideo(OPEN_ID, "viejo", AYER, 500L, 50L, 5L, 1L, t),
                new TiktokFotoVideo(OPEN_ID, "nuevo", AYER, null, null, null, null, t)));
        when(videos.findByOpenIdAndVideoIdIn(any(), any())).thenReturn(List.of(
                new TiktokVideo(OPEN_ID, "viejo", Instant.parse("2026-10-01T14:00:00Z"), "<b>&</b>", 20, "https://tiktok.example/viejo", t),
                new TiktokVideo(OPEN_ID, "nuevo", Instant.parse("2026-10-11T14:00:00Z"), null, null, null, t)));

        VideosLeidos copia = cache.videos(false);

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("TikTok no respondió.");
        assertThat(copia.dia()).isEqualTo(AYER);
        assertThat(copia.generadoEn()).isEqualTo(t);
        assertThat(copia.videos()).extracting(VideoTiktok::id).containsExactly("nuevo", "viejo");
        assertThat(copia.videos()).allSatisfy(v -> assertThat(v.portada()).isNull());
        assertThat(copia.videos().getFirst().vistas()).isNull();
        assertThat(copia.videos().getLast().titulo()).isEqualTo("<b>&</b>");
        assertThat(copia.videos().getLast().vistas()).isEqualTo(500L);
    }
}
