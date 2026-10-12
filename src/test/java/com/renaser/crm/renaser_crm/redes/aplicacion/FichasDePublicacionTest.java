package com.renaser.crm.renaser_crm.redes.aplicacion;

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
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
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
 * en memoria: qué se valida, qué cuenta se puede abrir, la clave {@code ficha:ig:<mediaId>} y la copia.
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

    private final RelojAMano reloj = new RelojAMano();
    private final LectorDeFichas lector = new LectorDeFichas(reloj);
    private final Map<String, String> tabla = new ConcurrentHashMap<>();
    private final Map<String, String> tablaDetalle = new ConcurrentHashMap<>();
    private final CacheRedes cache = new CacheRedes(new ResumenesDeCuenta(lector, reloj), lector, copias(),
            copiasDetalle(), JsonMapper.builder().build(), reloj);
    private final FichasDePublicacion fichas = new FichasDePublicacion(lector, cache);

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
}
