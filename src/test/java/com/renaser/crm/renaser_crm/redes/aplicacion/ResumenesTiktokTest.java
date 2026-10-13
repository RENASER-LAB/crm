package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok.PerfilLeido;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok.VideosLeidos;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Cifras;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.PuntoSerie;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Resumen;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Video;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Videos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideoRepository;

/**
 * Resumen y Contenido de TikTok (specs/007, T038 y T043, research R8): el cambio contra la primera foto del
 * periodo, la serie con huecos, las vistas ganadas, la marca del periodo y ninguna cifra inventada. Hoy es el
 * 13/10/2026 en Lima. Todo inventado.
 */
class ResumenesTiktokTest {

    private static final String OPEN_ID = "open-id-de-prueba";
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final LocalDate HOY = LocalDate.parse("2026-10-13");
    private static final Instant AHORA = Instant.parse("2026-10-13T15:00:00Z");

    private final CacheTiktok cache = mock(CacheTiktok.class);
    private final TiktokFotoCuentaRepository fotosCuenta = mock(TiktokFotoCuentaRepository.class);
    private final TiktokFotoVideoRepository fotosVideo = mock(TiktokFotoVideoRepository.class);
    private final ResumenesTiktok resumenes = new ResumenesTiktok(cache, fotosCuenta, fotosVideo,
            Clock.fixed(AHORA, ZoneOffset.UTC));

    private static PerfilTiktok perfil(Long seguidores, Long seguidos, Long meGusta, Long videos) {
        return new PerfilTiktok(OPEN_ID, "cuenta_prueba", "Cuenta de Prueba", "data:image/svg+xml,x", seguidores,
                seguidos, meGusta, videos);
    }

    private static TiktokFotoCuenta foto(LocalDate dia, Long seguidores, Long seguidos, Long meGusta, Long videos) {
        return new TiktokFotoCuenta(OPEN_ID, dia, seguidores, seguidos, meGusta, videos, "cuenta_prueba",
                "Cuenta de Prueba", dia.atTime(6, 0).atZone(LIMA).toInstant());
    }

    private void enVivo(PerfilTiktok perfil) {
        when(cache.perfil(false)).thenReturn(new PerfilLeido(OPEN_ID, perfil, HOY, AHORA, false, null));
    }

    private void fotosDelPeriodo(LocalDate desde, TiktokFotoCuenta... fotos) {
        when(fotosCuenta.findByOpenIdAndDiaBetweenOrderByDiaAsc(OPEN_ID, desde, HOY)).thenReturn(List.of(fotos));
    }

    @Test
    @DisplayName("el cambio contra la primera foto del periodo; la serie solo con los días con foto; un nulo nunca es 0")
    void resumen() {
        enVivo(perfil(1_000L, 50L, null, 30L));
        fotosDelPeriodo(HOY.minusDays(7),
                foto(HOY.minusDays(6), 950L, 48L, 700L, 28L),
                foto(HOY.minusDays(3), null, 49L, 800L, 29L),
                foto(HOY, 1_000L, 50L, 900L, 30L));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaAsc(OPEN_ID)).thenReturn(Optional.of(foto(HOY.minusDays(40), 1L, 1L, 1L, 1L)));

        Resumen r = resumenes.resumen(7, false);

        assertThat(r.periodo().dias()).isEqualTo(7);
        assertThat(r.periodo().desde()).isEqualTo(HOY.minusDays(7));
        assertThat(r.periodo().hasta()).isEqualTo(HOY);
        assertThat(r.ahora()).isEqualTo(new Cifras(1_000L, 50L, null, 30L));
        assertThat(r.cambio().desdeFecha()).isEqualTo(HOY.minusDays(6));
        assertThat(r.cambio().cifras()).isEqualTo(new Cifras(50L, 2L, null, 2L));
        assertThat(r.serieSeguidores()).containsExactly(new PuntoSerie(HOY.minusDays(6), 950L),
                new PuntoSerie(HOY, 1_000L));
        assertThat(r.datosDesde()).isEqualTo(HOY.minusDays(40));
        assertThat(r.noDisponibles()).containsExactly("ALCANCE", "TIEMPO_DE_VISIONADO", "FUENTES_DE_TRAFICO", "AUDIENCIA");
        assertThat(r.cuenta().usuario()).isEqualTo("cuenta_prueba");
        assertThat(r.cuenta().foto()).isNotNull();
        assertThat(r.copia()).isFalse();
        assertThat(r.generadoEn()).isEqualTo(AHORA);
    }

    @Test
    @DisplayName("con menos de dos puntos (solo la foto de hoy, o ninguna) no hay cambio")
    void sinCambio() {
        enVivo(perfil(1_000L, 50L, 900L, 30L));
        fotosDelPeriodo(HOY.minusDays(30), foto(HOY, 1_000L, 50L, 900L, 30L));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaAsc(OPEN_ID)).thenReturn(Optional.of(foto(HOY, 1L, 1L, 1L, 1L)));

        Resumen r = resumenes.resumen(30, false);

        assertThat(r.cambio()).isNull();
        assertThat(r.datosDesde()).isEqualTo(HOY);
        assertThat(r.serieSeguidores()).hasSize(1);

        fotosDelPeriodo(HOY.minusDays(14));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaAsc(OPEN_ID)).thenReturn(Optional.empty());
        Resumen vacio = resumenes.resumen(14, false);
        assertThat(vacio.cambio()).isNull();
        assertThat(vacio.datosDesde()).isNull();
        assertThat(vacio.serieSeguidores()).isEmpty();
    }

    @Test
    @DisplayName("la copia: «ahora» es la última foto, y el cambio se mide contra una foto anterior a ella")
    void copia() {
        when(cache.perfil(false)).thenReturn(new PerfilLeido(OPEN_ID, perfil(990L, null, 880L, 29L), HOY.minusDays(1),
                AHORA.minusSeconds(3600 * 30), true, "TikTok no respondió."));
        fotosDelPeriodo(HOY.minusDays(7), foto(HOY.minusDays(1), 990L, null, 880L, 29L));
        when(fotosCuenta.findFirstByOpenIdOrderByDiaAsc(OPEN_ID)).thenReturn(Optional.empty());

        Resumen r = resumenes.resumen(7, false);
        assertThat(r.copia()).isTrue();
        assertThat(r.copiaMotivo()).isEqualTo("TikTok no respondió.");
        assertThat(r.cambio()).as("la única foto es la propia copia").isNull();

        fotosDelPeriodo(HOY.minusDays(7), foto(HOY.minusDays(5), 900L, 10L, 800L, 27L),
                foto(HOY.minusDays(1), 990L, null, 880L, 29L));
        Resumen conDos = resumenes.resumen(7, false);
        assertThat(conDos.cambio().desdeFecha()).isEqualTo(HOY.minusDays(5));
        assertThat(conDos.cambio().cifras()).isEqualTo(new Cifras(90L, null, 80L, 2L));
    }

    @Test
    @DisplayName("un periodo que no es 7, 14 o 30: IllegalArgumentException, sin leer nada")
    void periodoInvalido() {
        assertThatThrownBy(() -> resumenes.resumen(8, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resumenes.videos(0, true)).isInstanceOf(IllegalArgumentException.class);
        verify(cache, never()).perfil(anyBoolean());
        verify(cache, never()).videos(anyBoolean());
    }

    @Test
    @DisplayName("actualizar llega a la caché")
    void actualizar() {
        when(cache.perfil(true)).thenReturn(new PerfilLeido(OPEN_ID, perfil(1L, 1L, 1L, 1L), HOY, AHORA, false, null));
        when(fotosCuenta.findByOpenIdAndDiaBetweenOrderByDiaAsc(eq(OPEN_ID), eq(HOY.minusDays(30)), eq(HOY)))
                .thenReturn(List.of());

        resumenes.resumen(30, true);

        verify(cache).perfil(true);
    }

    // ------------------------------------------------------------------ Contenido (T043)

    private static VideoTiktok video(String id, Instant publicado, Long vistas) {
        return new VideoTiktok(id, publicado, "Título " + id, 30, "https://tiktok.example/" + id, "data:x", vistas, 1L,
                1L, null);
    }

    private static Instant enLima(LocalDate dia, int hora, int minuto) {
        return dia.atTime(hora, minuto).atZone(LIMA).toInstant();
    }

    @Test
    @DisplayName("los vídeos de más a menos vistas (los sin vistas al final), con las ganadas y la marca del periodo")
    void videos() {
        VideoTiktok reciente = video("reciente", enLima(HOY.minusDays(2), 9, 0), 100L);
        VideoTiktok viejo = video("viejo", enLima(HOY.minusDays(40), 9, 0), 500L);
        VideoTiktok sinVistas = video("sin-vistas", null, null);
        when(cache.videos(false)).thenReturn(new VideosLeidos(OPEN_ID, List.of(reciente, sinVistas, viejo), HOY, AHORA,
                false, null));
        Instant t = AHORA;
        when(fotosVideo.findByOpenIdAndDiaBetweenOrderByDiaAsc(OPEN_ID, HOY.minusDays(30), HOY)).thenReturn(List.of(
                new TiktokFotoVideo(OPEN_ID, "viejo", HOY.minusDays(20), 300L, null, null, null, t),
                new TiktokFotoVideo(OPEN_ID, "viejo", HOY.minusDays(10), 400L, null, null, null, t),
                new TiktokFotoVideo(OPEN_ID, "reciente", HOY.minusDays(1), 60L, null, null, null, t),
                new TiktokFotoVideo(OPEN_ID, "reciente", HOY, 100L, null, null, null, t),
                new TiktokFotoVideo(OPEN_ID, "sin-vistas", HOY.minusDays(1), 5L, null, null, null, t)));

        Videos r = resumenes.videos(30, false);

        assertThat(r.videos()).extracting(Video::id).containsExactly("viejo", "reciente", "sin-vistas");
        Video v0 = r.videos().get(0);
        assertThat(v0.vistasGanadas()).isEqualTo(200L);
        assertThat(v0.enPeriodo()).isFalse();
        Video v1 = r.videos().get(1);
        assertThat(v1.vistasGanadas()).isEqualTo(40L);
        assertThat(v1.enPeriodo()).isTrue();
        assertThat(v1.compartidos()).as("TikTok no lo dio: nulo, no 0").isNull();
        assertThat(v1.portada()).isEqualTo("data:x");
        Video v2 = r.videos().get(2);
        assertThat(v2.vistas()).isNull();
        assertThat(v2.vistasGanadas()).as("sin vistas de ahora no hay ganadas").isNull();
        assertThat(v2.enPeriodo()).isFalse();
        assertThat(r.periodo().desde()).isEqualTo(HOY.minusDays(30));
        assertThat(r.copia()).isFalse();
    }

    @Test
    @DisplayName("sin una foto del vídeo anterior a «ahora» no hay vistas ganadas; el periodo empieza en el día de Lima")
    void sinGanadasYBordeDelPeriodo() {
        VideoTiktok enElBorde = video("borde", enLima(HOY.minusDays(7), 0, 30), 80L);
        VideoTiktok fuera = video("fuera", enLima(HOY.minusDays(8), 23, 59), 70L);
        when(cache.videos(false)).thenReturn(new VideosLeidos(OPEN_ID, List.of(enElBorde, fuera), HOY, AHORA, false, null));
        when(fotosVideo.findByOpenIdAndDiaBetweenOrderByDiaAsc(OPEN_ID, HOY.minusDays(7), HOY)).thenReturn(List.of(
                new TiktokFotoVideo(OPEN_ID, "borde", HOY, 80L, null, null, null, AHORA)));

        Videos r = resumenes.videos(7, false);

        assertThat(r.videos()).extracting(Video::id).containsExactly("borde", "fuera");
        assertThat(r.videos().getFirst().vistasGanadas()).isNull();
        assertThat(r.videos().getFirst().enPeriodo()).isTrue();
        assertThat(r.videos().getLast().enPeriodo()).isFalse();
    }
}
