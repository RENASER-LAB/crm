package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.aplicacion.AutorizacionTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;

/** El TikTok falso de {@code dev} y de las pruebas (specs/007, T018). */
class TiktokFalsoTest {

    private static final Instant AHORA = Instant.parse("2026-10-13T17:00:00Z");
    private static final String RUTA = "/api/redes/tiktok/callback";

    private final TiktokFalso falso = new TiktokFalso(Clock.fixed(AHORA, ZoneOffset.UTC), RUTA);

    private TokensTiktok conectar() {
        return falso.canjear(TiktokFalso.CODIGO);
    }

    private List<VideoTiktok> todosLosVideos(String acceso) {
        List<VideoTiktok> videos = new ArrayList<>();
        Long cursor = null;
        for (int i = 0; i < 10; i++) {
            PaginaVideos pagina = falso.videos(acceso, cursor, 20);
            videos.addAll(pagina.videos());
            if (!pagina.hayMas()) break;
            cursor = pagina.cursor();
        }
        return videos;
    }

    @Test
    @DisplayName("«Conectar» vuelve en el acto a la ruta de vuelta del CRM, sin dominio, con el código, el state y los cuatro permisos")
    void urlDeAutorizacion() {
        String url = falso.urlAutorizacion("estado-de-prueba_-AZ09");

        URI uri = URI.create(url);
        assertThat(uri.getHost()).as("no sale del CRM").isNull();
        assertThat(uri.getPath()).isEqualTo(RUTA);
        Map<String, String> parametros = UriComponentsBuilder.fromUriString(url).build().getQueryParams()
                .toSingleValueMap();
        assertThat(parametros).containsEntry("code", TiktokFalso.CODIGO)
                .containsEntry("state", "estado-de-prueba_-AZ09")
                .containsEntry("scopes", String.join(",", AutorizacionTiktok.PERMISOS));
    }

    @Test
    @DisplayName("canjear da los cuatro permisos, 24 h de acceso y 365 días de renovación; otro código no vale")
    void canjear() {
        TokensTiktok tokens = conectar();

        assertThat(tokens.openId()).isEqualTo(TiktokFalso.OPEN_ID);
        assertThat(tokens.permisos()).containsExactlyElementsOf(AutorizacionTiktok.PERMISOS);
        assertThat(tokens.faltan(AutorizacionTiktok.PERMISOS)).isEmpty();
        assertThat(tokens.accesoVenceEn()).isEqualTo(AHORA.plus(Duration.ofHours(24)));
        assertThat(tokens.renovacionVenceEn()).isEqualTo(AHORA.plus(Duration.ofDays(365)));
        assertThat(tokens.acceso()).isNotEqualTo(conectar().acceso());

        assertThatThrownBy(() -> falso.canjear("CODIGO-INVENTADO"))
                .isInstanceOfSatisfying(FalloTiktok.Reconectar.class,
                        e -> assertThat(e.codigoTiktok()).isEqualTo("invalid_grant"));
    }

    @Test
    @DisplayName("renovar rota el permiso de renovación: el viejo ya no sirve y el nuevo sí")
    void renovarRota() {
        TokensTiktok primero = conectar();

        TokensTiktok renovado = falso.renovar(primero.renovacion());

        assertThat(renovado.renovacion()).isNotEqualTo(primero.renovacion());
        assertThat(renovado.acceso()).isNotEqualTo(primero.acceso());
        assertThat(falso.perfil(renovado.acceso()).usuario()).isEqualTo(TiktokFalso.USUARIO);
        assertThatThrownBy(() -> falso.renovar(primero.renovacion())).isInstanceOf(FalloTiktok.Reconectar.class);
        assertThatCode(() -> falso.renovar(renovado.renovacion())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("retirar invalida todos los permisos de la cuenta, y repetirlo no falla")
    void retirar() {
        TokensTiktok tokens = conectar();

        falso.retirar(tokens.acceso());

        assertThatThrownBy(() -> falso.perfil(tokens.acceso())).isInstanceOf(FalloTiktok.Reconectar.class);
        assertThatThrownBy(() -> falso.renovar(tokens.renovacion())).isInstanceOf(FalloTiktok.Reconectar.class);
        assertThatCode(() -> falso.retirar(tokens.acceso())).doesNotThrowAnyException();
        assertThatCode(() -> falso.retirar(null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("el perfil de @renaser_demo, con sus cuatro cifras y una foto data: que no sale a ningún sitio")
    void perfil() {
        PerfilTiktok perfil = falso.perfil(conectar().acceso());

        assertThat(perfil.openId()).isEqualTo(TiktokFalso.OPEN_ID);
        assertThat(perfil.usuario()).isEqualTo("renaser_demo");
        assertThat(perfil.nombre()).isEqualTo("Renaser Demo");
        assertThat(perfil.foto()).startsWith("data:image/svg+xml,");
        assertThat(perfil.seguidores()).isBetween(12_000L, 20_000L);
        assertThat(perfil.seguidos()).isNotNull();
        assertThat(perfil.meGusta()).isNotNull();
        assertThat(perfil.videos()).isEqualTo(45L);
    }

    @Test
    @DisplayName("los seguidores crecen de un día para otro: la foto diaria de dev tiene evolución")
    void seguidoresCrecen() {
        TiktokFalso manana = new TiktokFalso(Clock.fixed(AHORA.plus(Duration.ofDays(1)), ZoneOffset.UTC), RUTA);

        long hoy = falso.perfil(conectar().acceso()).seguidores();
        long luego = manana.perfil(manana.canjear(TiktokFalso.CODIGO).acceso()).seguidores();

        assertThat(luego - hoy).isEqualTo(7);
    }

    @Test
    @DisplayName("45 vídeos en tres páginas de 20, del más nuevo al más viejo, con el cursor como en TikTok")
    void videosPorPaginas() {
        String acceso = conectar().acceso();

        PaginaVideos primera = falso.videos(acceso, null, 20);
        assertThat(primera.videos()).hasSize(20);
        assertThat(primera.hayMas()).isTrue();
        assertThat(primera.cursor()).isEqualTo(primera.videos().getLast().publicadoEn().toEpochMilli());

        PaginaVideos tope = falso.videos(acceso, null, 50);
        assertThat(tope.videos()).as("TikTok no da más de 20").hasSize(20);

        List<VideoTiktok> todos = todosLosVideos(acceso);
        assertThat(todos).hasSize(TiktokFalso.VIDEOS);
        assertThat(todos).extracting(VideoTiktok::id).doesNotHaveDuplicates();
        assertThat(todos).extracting(VideoTiktok::publicadoEn)
                .isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(todos.getFirst().publicadoEn()).as("ninguno en el futuro").isBeforeOrEqualTo(AHORA)
                .isAfter(AHORA.minus(Duration.ofDays(3)));

        PaginaVideos ultima = falso.videos(acceso, todos.get(39).publicadoEn().toEpochMilli(), 20);
        assertThat(ultima.videos()).hasSize(5);
        assertThat(ultima.hayMas()).isFalse();
        assertThat(ultima.cursor()).isNull();
    }

    @Test
    @DisplayName("un vídeo con el título <b>&</b>, otro sin título ni compartidos (nulo, nunca 0) y nada que salga a la red")
    void casosDeLosVideos() {
        List<VideoTiktok> todos = todosLosVideos(conectar().acceso());

        assertThat(todos).filteredOn(v -> TiktokFalso.TITULO_CON_HTML.equals(v.titulo())).hasSize(1);
        assertThat(todos).filteredOn(v -> v.titulo() == null).singleElement()
                .satisfies(v -> {
                    assertThat(v.compartidos()).isNull();
                    assertThat(v.vistas()).isNotNull();
                });
        assertThat(todos).allSatisfy(v -> {
            assertThat(v.id()).hasSize(19).startsWith("7");
            assertThat(v.portada()).startsWith("data:image/svg+xml,");
            assertThat(v.enlace()).startsWith("https://tiktok.example/@renaser_demo/video/");
            assertThat(v.duracionS()).isPositive();
        });
    }

    @Test
    @DisplayName("el mismo vídeo es el mismo mañana, con más vistas")
    void videosEstables() {
        TiktokFalso manana = new TiktokFalso(Clock.fixed(AHORA.plus(Duration.ofDays(1)), ZoneOffset.UTC), RUTA);
        Map<String, VideoTiktok> hoy = todosLosVideos(conectar().acceso()).stream()
                .collect(Collectors.toMap(VideoTiktok::id, v -> v));

        List<VideoTiktok> luego = new ArrayList<>();
        String acceso = manana.canjear(TiktokFalso.CODIGO).acceso();
        Long cursor = null;
        do {
            PaginaVideos pagina = manana.videos(acceso, cursor, 20);
            luego.addAll(pagina.videos());
            cursor = pagina.hayMas() ? pagina.cursor() : null;
        } while (cursor != null);

        List<VideoTiktok> comunes = luego.stream().filter(v -> hoy.containsKey(v.id())).toList();
        assertThat(comunes).hasSizeGreaterThanOrEqualTo(VIDEOS_COMUNES_MINIMOS);
        assertThat(comunes).allSatisfy(v -> {
            VideoTiktok antes = hoy.get(v.id());
            assertThat(v.titulo()).isEqualTo(antes.titulo());
            assertThat(v.publicadoEn()).isEqualTo(antes.publicadoEn());
            assertThat(v.vistas()).isGreaterThan(antes.vistas());
        });
    }

    private static final int VIDEOS_COMUNES_MINIMOS = 44;

    @Test
    @DisplayName("los fallos que se pueden simular, y NINGUNO lo deja como estaba")
    void fallos() {
        TokensTiktok tokens = conectar();

        falso.simular(Fallo.CAIDO);
        assertThatThrownBy(() -> falso.perfil(tokens.acceso())).isInstanceOf(FalloTiktok.NoDisponible.class);
        assertThatThrownBy(() -> falso.canjear(TiktokFalso.CODIGO)).isInstanceOf(FalloTiktok.NoDisponible.class);

        falso.simular(Fallo.LIMITE);
        assertThatThrownBy(() -> falso.videos(tokens.acceso(), null, 20)).isInstanceOf(FalloTiktok.LimiteDeLlamadas.class);

        falso.simular(Fallo.RENOVACION_RECHAZADA);
        assertThatThrownBy(() -> falso.renovar(tokens.renovacion())).isInstanceOf(FalloTiktok.Reconectar.class);

        falso.simular(Fallo.FALTAN_PERMISOS);
        assertThat(falso.canjear(TiktokFalso.CODIGO).faltan(AutorizacionTiktok.PERMISOS))
                .containsExactly("user.info.stats", "video.list");
        assertThat(falso.urlAutorizacion("s")).contains("scopes=user.info.basic,user.info.profile&");

        falso.simular(Fallo.OTRA_CUENTA);
        TokensTiktok otra = falso.canjear(TiktokFalso.CODIGO);
        assertThat(otra.openId()).isEqualTo(TiktokFalso.OTRO_OPEN_ID);
        assertThat(falso.perfil(otra.acceso()).usuario()).isEqualTo(TiktokFalso.OTRO_USUARIO);
        assertThat(falso.videos(otra.acceso(), null, 20).videos()).isEmpty();

        falso.simular(null);
        assertThat(falso.perfil(tokens.acceso()).usuario()).isEqualTo(TiktokFalso.USUARIO);
    }

    @Test
    @DisplayName("ACCESO_INVALIDO es de una vez: el permiso viejo da access_token_invalid y una renovación lo arregla")
    void accesoInvalido() {
        TokensTiktok tokens = conectar();

        falso.simular(Fallo.ACCESO_INVALIDO);

        assertThatThrownBy(() -> falso.perfil(tokens.acceso()))
                .isInstanceOfSatisfying(FalloTiktok.Reconectar.class,
                        e -> assertThat(e.codigoTiktok()).isEqualTo("access_token_invalid"));
        assertThat(falso.perfil(falso.renovar(tokens.renovacion()).acceso()).usuario()).isEqualTo(TiktokFalso.USUARIO);
    }
}
