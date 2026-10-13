package com.renaser.crm.renaser_crm.redes.aplicacion;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.FOTO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_UNO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.SIN_CIFRAS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO_SIN_ANALYZE;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_POST;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_REEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedesTest.RelojAMano;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalle;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalleRepository;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedes;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedesRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.json.JsonMapper;

/**
 * El servicio de las fichas (specs/008, T019) con el lector falso, la caché de verdad y las tablas de copias
 * en memoria: qué se valida, qué cuenta se puede abrir, la clave {@code ficha:ig:<mediaId>} y la copia. Desde
 * T037, lo mismo con la ficha de Facebook ({@code ficha:fb:<postId>}).
 */
class FichasDePublicacionTest {

    /** El falso, contando cuántas fichas se le piden. */
    static final class LectorDeFichas extends LectorInstagramFalso {
        final AtomicInteger fichas = new AtomicInteger();

        LectorDeFichas(RelojAMano reloj) {
            super(reloj);
        }

        @Override
        public FichaInstagram ficha(String igId, String mediaId) {
            fichas.incrementAndGet();
            return super.ficha(igId, mediaId);
        }
    }

    /** El falso de Facebook, contando las fichas y con qué se piden. */
    static final class FacebookDeFichas extends LectorFacebookFalso {
        final AtomicInteger fichas = new AtomicInteger();
        final Map<String, Boolean> conEstadisticas = new ConcurrentHashMap<>();

        FacebookDeFichas(RelojAMano reloj) {
            super(reloj);
        }

        @Override
        public FichaFacebook ficha(String paginaId, String postId, boolean estadisticas) {
            fichas.incrementAndGet();
            conEstadisticas.put(postId, estadisticas);
            return super.ficha(paginaId, postId, estadisticas);
        }
    }

    private final RelojAMano reloj = new RelojAMano();
    private final LectorDeFichas lector = new LectorDeFichas(reloj);
    private final FacebookDeFichas facebook = new FacebookDeFichas(reloj);
    private final Map<String, String> tabla = new ConcurrentHashMap<>();
    private final Map<String, String> tablaDetalle = new ConcurrentHashMap<>();
    private final CacheRedes cache = new CacheRedes(new ResumenesDeCuenta(lector, reloj), lector, copias(),
            copiasDetalle(), JsonMapper.builder().build(), reloj);
    private final FichasDePublicacion fichas = new FichasDePublicacion(lector, facebook, cache,
            new PaginasDeFacebook(facebook, cache, reloj));

    private CopiaRedesRepository copias() {
        CopiaRedesRepository repo = mock(CopiaRedesRepository.class);
        when(repo.save(any(CopiaRedes.class))).thenAnswer(i -> {
            CopiaRedes c = i.getArgument(0);
            tabla.put(c.getClave(), c.getDatos());
            return c;
        });
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tabla.get((String) i.getArgument(0)))
                .map(d -> new CopiaRedes(i.getArgument(0), d, reloj.instant())));
        when(repo.existsById(anyString())).thenAnswer(i -> tabla.containsKey((String) i.getArgument(0)));
        return repo;
    }

    private CopiaDetalleRepository copiasDetalle() {
        CopiaDetalleRepository repo = mock(CopiaDetalleRepository.class);
        when(repo.save(any(CopiaDetalle.class))).thenAnswer(i -> {
            CopiaDetalle c = i.getArgument(0);
            tablaDetalle.put(c.getClave(), c.getDatos());
            return c;
        });
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tablaDetalle.get((String) i.getArgument(0)))
                .map(d -> new CopiaDetalle(i.getArgument(0), d, reloj.instant())));
        when(repo.existsById(anyString())).thenAnswer(i -> tablaDetalle.containsKey((String) i.getArgument(0)));
        return repo;
    }

    @Test
    @DisplayName("la ficha de una publicación de la cuenta, con el usuario de la lista de cuentas")
    void ficha() {
        FichaInstagram ficha = fichas.fichaInstagram(IG_UNO, FICHA_POST, false);

        assertThat(ficha.id()).isEqualTo(FICHA_POST);
        assertThat(ficha.igId()).isEqualTo(IG_UNO);
        assertThat(ficha.usuario()).isEqualTo("cuenta.prueba.uno");
        assertThat(ficha.copia()).isFalse();
        assertThat(ficha.generadoEn()).isEqualTo(reloj.instant());
    }

    @Test
    @DisplayName("400 si el igId no son dígitos o el mediaId tiene otros caracteres o pasa de 80, sin preguntar a Meta")
    void validaciones() {
        assertThatThrownBy(() -> fichas.fichaInstagram("abc", FICHA_POST, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaInstagram(null, FICHA_POST, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, "uno.1", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, "a".repeat(81), false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, "", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(lector.fichas).hasValue(0);
        assertThat(FichasDePublicacion.ID_PUBLICACION.matcher("17895695668004550").matches()).isTrue();
        assertThat(FichasDePublicacion.ID_PUBLICACION.matcher("a".repeat(80)).matches()).isTrue();
    }

    @Test
    @DisplayName("404: una cuenta que la clave no lee, y una publicación de la otra cuenta, también desde la caché")
    void otraCuenta() {
        assertThatThrownBy(() -> fichas.fichaInstagram("123", FICHA_POST, false))
                .isInstanceOf(RecursoNoEncontradoException.class);
        assertThat(lector.fichas).as("sin preguntar a Meta por la publicación").hasValue(0);

        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, "dos-1", false))
                .isInstanceOf(RecursoNoEncontradoException.class);

        fichas.fichaInstagram(IG_UNO, FICHA_POST, false);
        assertThatThrownBy(() -> fichas.fichaInstagram(IG_DOS, FICHA_POST, false))
                .as("la clave ficha:ig: no lleva la cuenta: la ficha guardada se vuelve a comprobar")
                .isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    @DisplayName("la borrada sube como PublicacionNoExiste, sin copia y sin quedarse en memoria")
    void borrada() {
        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, FICHA_BORRADA, false))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, FICHA_BORRADA, false))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThat(lector.fichas).hasValue(2);
        assertThat(tablaDetalle).doesNotContainKey("ficha:ig:" + FICHA_BORRADA);
    }

    @Test
    @DisplayName("10 minutos en memoria con la clave ficha:ig:<mediaId>; «actualizar» la pide de nuevo")
    void cache() {
        fichas.fichaInstagram(IG_UNO, FICHA_REEL, false);
        fichas.fichaInstagram(IG_UNO, FICHA_REEL, false);
        assertThat(lector.fichas).hasValue(1);
        assertThat(tablaDetalle).containsKey("ficha:ig:" + FICHA_REEL);
        assertThat(tabla).doesNotContainKey("ficha:ig:" + FICHA_REEL);

        fichas.fichaInstagram(IG_UNO, FICHA_REEL, true);
        assertThat(lector.fichas).hasValue(2);

        reloj.avanzar(Duration.ofMinutes(11));
        fichas.fichaInstagram(IG_UNO, FICHA_REEL, false);
        assertThat(lector.fichas).hasValue(3);
    }

    @Test
    @DisplayName("si Meta falla, la última ficha buena marcada como copia; sin copia, el fallo sube")
    void copia() {
        FichaInstagram buena = fichas.fichaInstagram(IG_UNO, FICHA_REEL, false);

        lector.simular(Fallo.META_CAIDA);
        FichaInstagram copia = fichas.fichaInstagram(IG_UNO, FICHA_REEL, true);
        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("Meta no respondió (simulado).");
        assertThat(copia.generadoEn()).isEqualTo(buena.generadoEn());
        assertThat(copia.usuario()).isEqualTo("cuenta.prueba.uno");
        assertThat(copia.resumen()).isEqualTo(buena.resumen());

        assertThatThrownBy(() -> fichas.fichaInstagram(IG_UNO, FICHA_POST, false))
                .isInstanceOf(FalloMeta.NoDisponible.class);
    }

    // ------------------------------------------------------------------ Facebook (T037)

    @Test
    @DisplayName("Facebook: la ficha con el nombre de la página de la lista; con ANALYZE se piden las estadísticas, sin él no")
    void fichaFacebook() {
        FichaFacebook ficha = fichas.fichaFacebook(PAGINA_UNO, FOTO, false);

        assertThat(ficha.id()).isEqualTo(FOTO);
        assertThat(ficha.paginaId()).isEqualTo(PAGINA_UNO);
        assertThat(ficha.paginaNombre()).isEqualTo("Página de prueba uno");
        assertThat(ficha.copia()).isFalse();
        assertThat(facebook.conEstadisticas).containsEntry(FOTO, true);

        FichaFacebook sinAnalyze = fichas.fichaFacebook(PAGINA_DOS, VIDEO_SIN_ANALYZE, false);
        assertThat(facebook.conEstadisticas).containsEntry(VIDEO_SIN_ANALYZE, false);
        assertThat(sinAnalyze.paginaNombre()).isEqualTo("Página de prueba dos");
        assertThat(sinAnalyze.resumen().espectadores().motivo()).isEqualTo(Motivo.PERMISO);
    }

    @Test
    @DisplayName("Facebook: 400 con ids inválidos y 404 si el postId no empieza por {paginaId}_ o la clave no lee la página, sin preguntar por la ficha")
    void fichaFacebookValidaciones() {
        assertThatThrownBy(() -> fichas.fichaFacebook("abc", FOTO, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaFacebook(null, FOTO, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaFacebook(PAGINA_UNO, "1.2", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaFacebook(PAGINA_UNO, "a".repeat(81), false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fichas.fichaFacebook(PAGINA_UNO, PAGINA_DOS + "_1", false))
                .as("una publicación de otra página").isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> fichas.fichaFacebook(PAGINA_UNO, PAGINA_UNO + "1_1", false))
                .as("el prefijo es la página entera más «_»").isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> fichas.fichaFacebook("123", "123_1", false))
                .as("una página que la clave no lee").isInstanceOf(RecursoNoEncontradoException.class);
        assertThat(facebook.fichas).hasValue(0);
    }

    @Test
    @DisplayName("Facebook: 10 minutos en memoria con ficha:fb:<postId> en redes_copia_detalle; «actualizar»; la borrada sin copia")
    void fichaFacebookCache() {
        fichas.fichaFacebook(PAGINA_UNO, VIDEO, false);
        fichas.fichaFacebook(PAGINA_UNO, VIDEO, false);
        assertThat(facebook.fichas).hasValue(1);
        assertThat(tablaDetalle).containsKey("ficha:fb:" + VIDEO);
        assertThat(tabla).doesNotContainKey("ficha:fb:" + VIDEO);

        fichas.fichaFacebook(PAGINA_UNO, VIDEO, true);
        assertThat(facebook.fichas).hasValue(2);
        reloj.avanzar(Duration.ofMinutes(11));
        fichas.fichaFacebook(PAGINA_UNO, VIDEO, false);
        assertThat(facebook.fichas).hasValue(3);

        assertThatThrownBy(() -> fichas.fichaFacebook(PAGINA_UNO, BORRADA, false))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThat(tablaDetalle).doesNotContainKey("ficha:fb:" + BORRADA);
    }

    @Test
    @DisplayName("Facebook: si Meta falla, la última ficha buena marcada como copia (con el nombre de la página); sin copia, el fallo sube")
    void fichaFacebookCopia() {
        FichaFacebook buena = fichas.fichaFacebook(PAGINA_UNO, VIDEO, false);

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        FichaFacebook copia = fichas.fichaFacebook(PAGINA_UNO, VIDEO, true);
        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("Meta no respondió (simulado).");
        assertThat(copia.paginaNombre()).isEqualTo("Página de prueba uno");
        assertThat(copia.reproduccion()).isEqualTo(buena.reproduccion());
        assertThat(copia.generadoEn()).isEqualTo(buena.generadoEn());

        assertThatThrownBy(() -> fichas.fichaFacebook(PAGINA_UNO, FOTO, false))
                .isInstanceOf(FalloMeta.NoDisponible.class);
    }

    @Test
    @DisplayName("Facebook: una ficha a medias (FALLO_META) se guarda si no hay copia; la copia nunca lleva una clave")
    void fichaFacebookParcial() {
        fichas.fichaFacebook(PAGINA_UNO, SIN_CIFRAS, false);
        assertThat(tablaDetalle.get("ficha:fb:" + SIN_CIFRAS)).as("research R8: sin copia, cualquiera")
                .contains("FALLO_META");

        fichas.fichaFacebook(PAGINA_UNO, FOTO, false);
        assertThat(tablaDetalle.get("ficha:fb:" + FOTO)).doesNotContain("FALLO_META").doesNotContain("CLAVE-DE");
    }
}
