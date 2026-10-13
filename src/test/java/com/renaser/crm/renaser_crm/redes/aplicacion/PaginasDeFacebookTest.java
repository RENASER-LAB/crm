package com.renaser.crm.renaser_crm.redes.aplicacion;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedesTest.RelojAMano;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PublicacionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.PaginasDeFacebook.Paginas;
import com.renaser.crm.renaser_crm.redes.aplicacion.PaginasDeFacebook.PublicacionesPagina;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalle;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalleRepository;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedes;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedesRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.json.JsonMapper;

/**
 * El servicio de las páginas de Facebook (specs/008, T030) con los lectores falsos, la caché de verdad y las
 * tablas de copias en memoria: los permisos que faltan, la página que se puede abrir, las claves
 * {@code paginas} y {@code publicaciones:fb:<paginaId>}, la copia y ANALYZE.
 */
class PaginasDeFacebookTest {

    /** El falso de Facebook, contando cuántas veces se le pregunta y con qué. */
    static final class LectorContado extends LectorFacebookFalso {
        final AtomicInteger paginas = new AtomicInteger();
        final AtomicInteger publicaciones = new AtomicInteger();
        final Map<String, Boolean> conEstadisticas = new ConcurrentHashMap<>();

        LectorContado(RelojAMano reloj) {
            super(reloj);
        }

        @Override
        public List<PaginaFacebook> paginas() {
            paginas.incrementAndGet();
            return super.paginas();
        }

        @Override
        public List<PublicacionFacebook> publicaciones(String paginaId, boolean estadisticas) {
            publicaciones.incrementAndGet();
            conEstadisticas.put(paginaId, estadisticas);
            return super.publicaciones(paginaId, estadisticas);
        }
    }

    private final RelojAMano reloj = new RelojAMano();
    private final LectorInstagramFalso instagram = new LectorInstagramFalso(reloj);
    private final LectorContado facebook = new LectorContado(reloj);
    private final Map<String, String> tabla = new ConcurrentHashMap<>();
    private final Map<String, String> tablaDetalle = new ConcurrentHashMap<>();
    private final CacheRedes cache = new CacheRedes(new ResumenesDeCuenta(instagram, reloj), instagram, copias(),
            copiasDetalle(), JsonMapper.builder().build(), reloj);
    private final PaginasDeFacebook servicio = new PaginasDeFacebook(facebook, cache, reloj);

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
    @DisplayName("las páginas, sin permisos que falten, con la copia en redes_copia_detalle con la clave «paginas»")
    void paginas() {
        Paginas paginas = servicio.paginas(false);

        assertThat(paginas.paginas()).hasSize(2);
        assertThat(paginas.faltanFacebook()).isEmpty();
        assertThat(paginas.copia()).isFalse();
        assertThat(paginas.generadoEn()).isEqualTo(reloj.instant());
        assertThat(tablaDetalle).containsKey("paginas");
        assertThat(tabla).doesNotContainKey("paginas");
    }

    @Test
    @DisplayName("con permisos que faltan: lista vacía y faltanFacebook por su nombre, sin preguntar a Meta y sin copia")
    void faltanPermisos() {
        servicio.paginas(false);
        instagram.simular(LectorInstagramFalso.Fallo.FALTAN_PERMISOS_FACEBOOK);
        facebook.simular(LectorFacebookFalso.Fallo.FALTAN_PERMISOS);

        Paginas paginas = servicio.paginas(true);

        assertThat(paginas.paginas()).isEmpty();
        assertThat(paginas.faltanFacebook()).containsExactly("read_insights", "pages_read_user_content");
        assertThat(paginas.copia()).as("una copia vieja haría creer que los permisos siguen").isFalse();
        assertThat(facebook.paginas).as("solo la primera, antes de quitar los permisos").hasValue(1);

        assertThatThrownBy(() -> servicio.publicaciones(PAGINA_UNO, false))
                .as("sin permisos, ninguna página está entre las que lee la clave")
                .isInstanceOf(RecursoNoEncontradoException.class);
        assertThat(facebook.publicaciones).hasValue(0);
    }

    @Test
    @DisplayName("si el estado de la clave no se pudo leer, no se sabe: se intenta, y con Meta caída sale la copia")
    void estadoCaido() {
        servicio.paginas(false);
        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        // El estado del falso de Instagram nunca falla: aquí, uno que no se puede leer.
        CacheRedes cacheSinEstado = new CacheRedes(new ResumenesDeCuenta(instagram, reloj), new LectorInstagramFalso(reloj) {
            @Override
            public EstadoClave estadoClave() {
                throw new FalloMeta.NoDisponible("Meta no respondió (simulado).");
            }
        }, copias(), copiasDetalle(), JsonMapper.builder().build(), reloj);
        PaginasDeFacebook conEstadoCaido = new PaginasDeFacebook(facebook, cacheSinEstado, reloj);

        Paginas copia = conEstadoCaido.paginas(true);

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("Meta no respondió (simulado).");
        assertThat(copia.paginas()).hasSize(2);
        assertThat(copia.faltanFacebook()).isEmpty();
    }

    @Test
    @DisplayName("las publicaciones: 400 sin dígitos y 404 si la clave no lee la página, sin preguntar por ellas")
    void validaciones() {
        assertThatThrownBy(() -> servicio.publicaciones("abc", false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.publicaciones(null, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.publicaciones(PAGINA_UNO + "_1", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(facebook.paginas).as("el 400 no pregunta a nadie").hasValue(0);

        assertThatThrownBy(() -> servicio.publicaciones("123", false)).isInstanceOf(RecursoNoEncontradoException.class);
        assertThat(facebook.publicaciones).hasValue(0);
    }

    @Test
    @DisplayName("10 minutos en memoria con publicaciones:fb:<paginaId>; «actualizar» las pide de nuevo; la copia en detalle")
    void cache() {
        PublicacionesPagina primera = servicio.publicaciones(PAGINA_UNO, false);
        servicio.publicaciones(PAGINA_UNO, false);

        assertThat(primera.paginaId()).isEqualTo(PAGINA_UNO);
        assertThat(primera.publicaciones()).hasSize(12);
        assertThat(facebook.publicaciones).hasValue(1);
        assertThat(facebook.paginas).as("la lista de páginas también de memoria").hasValue(1);
        assertThat(tablaDetalle).containsKey("publicaciones:fb:" + PAGINA_UNO);

        servicio.publicaciones(PAGINA_UNO, true);
        assertThat(facebook.publicaciones).hasValue(2);

        reloj.avanzar(Duration.ofMinutes(11));
        servicio.publicaciones(PAGINA_UNO, false);
        assertThat(facebook.publicaciones).hasValue(3);
    }

    @Test
    @DisplayName("sin ANALYZE no se piden estadísticas; con ANALYZE, sí")
    void analyze() {
        servicio.publicaciones(PAGINA_UNO, false);
        PublicacionesPagina dos = servicio.publicaciones(PAGINA_DOS, false);

        assertThat(facebook.conEstadisticas).containsEntry(PAGINA_UNO, true).containsEntry(PAGINA_DOS, false);
        assertThat(dos.publicaciones()).allSatisfy(p -> assertThat(p.espectadores()).isNull());
    }

    @Test
    @DisplayName("si Meta falla, las últimas publicaciones buenas marcadas como copia; sin copia, el fallo sube")
    void copia() {
        PublicacionesPagina buena = servicio.publicaciones(PAGINA_UNO, false);

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        PublicacionesPagina copia = servicio.publicaciones(PAGINA_UNO, true);
        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("Meta no respondió (simulado).");
        assertThat(copia.generadoEn()).isEqualTo(buena.generadoEn());
        assertThat(copia.publicaciones()).isEqualTo(buena.publicaciones());

        assertThatThrownBy(() -> servicio.publicaciones(PAGINA_DOS, false)).isInstanceOf(FalloMeta.NoDisponible.class);
    }
}
