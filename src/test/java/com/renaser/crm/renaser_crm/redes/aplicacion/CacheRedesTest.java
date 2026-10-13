package com.renaser.crm.renaser_crm.redes.aplicacion;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenInstagram;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalle;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalleRepository;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedes;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedesRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.json.JsonMapper;

/**
 * La caché de 10 minutos y la copia guardada (specs/006, T010), con un reloj que se mueve a mano. Desde la
 * 008 (T014), también la tabla de cada clave, las fichas, la ficha parcial que no pisa la completa y la
 * limpieza de las entradas caducadas.
 */
class CacheRedesTest {

    /** Un reloj que solo avanza cuando la prueba lo pide. */
    static final class RelojAMano extends Clock {
        private Instant ahora = Instant.parse("2026-10-10T15:00:00Z");

        void avanzar(Duration tiempo) {
            ahora = ahora.plus(tiempo);
        }

        @Override
        public Instant instant() {
            return ahora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }

    /** El falso, contando cuántas veces se le pregunta. */
    static final class LectorContado extends LectorInstagramFalso {
        final AtomicInteger cuentas = new AtomicInteger();
        final AtomicInteger perfiles = new AtomicInteger();
        CountDownLatch frenoDeCuentas;

        LectorContado(Clock reloj) {
            super(reloj);
        }

        @Override
        public List<CuentaInstagram> cuentas() {
            cuentas.incrementAndGet();
            if (frenoDeCuentas != null) {
                try {
                    frenoDeCuentas.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return super.cuentas();
        }

        @Override
        public Perfil perfil(String igId) {
            perfiles.incrementAndGet();
            return super.perfil(igId);
        }
    }

    private final RelojAMano reloj = new RelojAMano();
    private final LectorContado lector = new LectorContado(reloj);
    private final Map<String, CopiaRedes> tabla = new ConcurrentHashMap<>();
    private final Map<String, CopiaDetalle> tablaDetalle = new ConcurrentHashMap<>();
    private final CacheRedes cache = new CacheRedes(new ResumenesDeCuenta(lector, reloj), lector, repositorio(),
            repositorioDetalle(), JsonMapper.builder().build(), reloj);

    /** La tabla redes_copia en memoria. */
    private CopiaRedesRepository repositorio() {
        CopiaRedesRepository repo = mock(CopiaRedesRepository.class);
        when(repo.save(any(CopiaRedes.class))).thenAnswer(i -> {
            CopiaRedes c = i.getArgument(0);
            tabla.put(c.getClave(), c);
            return c;
        });
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tabla.get((String) i.getArgument(0))));
        when(repo.existsById(anyString())).thenAnswer(i -> tabla.containsKey((String) i.getArgument(0)));
        return repo;
    }

    /** La tabla redes_copia_detalle (V26) en memoria. */
    private CopiaDetalleRepository repositorioDetalle() {
        CopiaDetalleRepository repo = mock(CopiaDetalleRepository.class);
        when(repo.save(any(CopiaDetalle.class))).thenAnswer(i -> {
            CopiaDetalle c = i.getArgument(0);
            tablaDetalle.put(c.getClave(), c);
            return c;
        });
        when(repo.findById(anyString()))
                .thenAnswer(i -> Optional.ofNullable(tablaDetalle.get((String) i.getArgument(0))));
        when(repo.existsById(anyString())).thenAnswer(i -> tablaDetalle.containsKey((String) i.getArgument(0)));
        return repo;
    }

    @Test
    @DisplayName("durante 10 minutos responde de memoria; después vuelve a preguntar a Meta")
    void caduca() {
        cache.resumen(IG_UNO, 30, false);
        reloj.avanzar(Duration.ofMinutes(9));
        cache.resumen(IG_UNO, 30, false);
        assertThat(lector.perfiles).hasValue(1);

        reloj.avanzar(Duration.ofMinutes(2));
        cache.resumen(IG_UNO, 30, false);
        assertThat(lector.perfiles).hasValue(2);
    }

    @Test
    @DisplayName("cada cuenta y periodo es su propia entrada, y «actualizar» pregunta de nuevo")
    void clavesYActualizar() {
        cache.resumen(IG_UNO, 30, false);
        cache.resumen(IG_UNO, 7, false);
        assertThat(lector.perfiles).hasValue(2);

        cache.resumen(IG_UNO, 30, true);
        assertThat(lector.perfiles).hasValue(3);
    }

    @Test
    @DisplayName("cada respuesta buena se guarda como copia, con su fecha")
    void guardaCopia() {
        cache.cuentas(false);
        cache.resumen(IG_UNO, 30, false);

        assertThat(tabla).containsKeys("cuentas", "resumen:" + IG_UNO + ":30");
        assertThat(tabla.get("cuentas").getGeneradoEn()).isEqualTo(reloj.instant());
        assertThat(tabla.get("cuentas").getDatos()).contains("cuenta.prueba.uno");
    }

    @Test
    @DisplayName("si Meta falla, devuelve la copia marcada, con su fecha original y el motivo")
    void copiaCuandoMetaFalla() {
        ResumenCuenta buena = cache.resumen(IG_UNO, 30, false);
        reloj.avanzar(Duration.ofHours(3));
        lector.simular(Fallo.META_CAIDA);

        ResumenCuenta copia = cache.resumen(IG_UNO, 30, false);

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).contains("no respondió");
        assertThat(copia.generadoEn()).isEqualTo(buena.generadoEn());
        assertThat(copia.totales()).isEqualTo(buena.totales());
        assertThat(copia.publicaciones()).isEqualTo(buena.publicaciones());

        CacheRedes.CuentasLeidas cuentas = cacheConCopiaDeCuentas();
        assertThat(cuentas.copia()).isTrue();
    }

    private CacheRedes.CuentasLeidas cacheConCopiaDeCuentas() {
        lector.simular(Fallo.NINGUNO);
        cache.cuentas(true);
        lector.simular(Fallo.CLAVE_INVALIDA);
        return cache.cuentas(true);
    }

    @Test
    @DisplayName("sin copia, el fallo de Meta sube; y un fallo no se queda en memoria")
    void sinCopia() {
        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> cache.resumen(IG_UNO, 30, false)).isInstanceOf(FalloMeta.NoDisponible.class);

        lector.simular(Fallo.NINGUNO);
        assertThat(cache.resumen(IG_UNO, 30, false).copia()).isFalse();
    }

    @Test
    @DisplayName("una cuenta ajena o un periodo raro no tienen copia que valga")
    void erroresSinCopia() {
        cache.resumen(IG_UNO, 30, false);

        assertThatThrownBy(() -> cache.resumen("123", 30, false)).isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> cache.resumen(IG_UNO, 90, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("el estado de la clave va en memoria, sin copia")
    void estado() {
        assertThat(cache.estado(false).clave()).isEqualTo(LectorInstagram.Clave.VALIDA);
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThat(cache.estado(false).clave()).as("sigue en memoria").isEqualTo(LectorInstagram.Clave.VALIDA);
        assertThat(cache.estado(true).clave()).isEqualTo(LectorInstagram.Clave.INVALIDA);
        assertThat(tabla).doesNotContainKey("estado");
    }

    @Test
    @DisplayName("dos peticiones a la vez hacen una sola pregunta a Meta")
    void unaSolaVez() throws Exception {
        lector.frenoDeCuentas = new CountDownLatch(1);
        try (var hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            var primera = hilos.submit(() -> cache.cuentas(false));
            var segunda = hilos.submit(() -> cache.cuentas(false));
            Thread.sleep(200);
            lector.frenoDeCuentas.countDown();

            assertThat(primera.get(5, TimeUnit.SECONDS).cuentas()).hasSize(2);
            assertThat(segunda.get(5, TimeUnit.SECONDS).cuentas()).hasSize(2);
        }
        assertThat(lector.cuentas).hasValue(1);
    }

    // ------------------------------------------------------------------ 008 (T014)

    @Test
    @DisplayName("la tabla de cada clave: las de la 006 a redes_copia, las de la 008 a redes_copia_detalle")
    void tablaDeCadaClave() {
        assertThat(CacheRedes.tablaDe("cuentas")).isEqualTo(CacheRedes.Tabla.REDES_COPIA);
        assertThat(CacheRedes.tablaDe("resumen:17841400000000001:30")).isEqualTo(CacheRedes.Tabla.REDES_COPIA);
        for (String clave : List.of("paginas", "publicaciones:fb:111", "ficha:ig:M1", "ficha:fb:111_222",
                "resumen:fb:111:7", "resumen:uno-1:30")) {
            assertThat(CacheRedes.tablaDe(clave)).as(clave).isEqualTo(CacheRedes.Tabla.REDES_COPIA_DETALLE);
        }
    }

    @Test
    @DisplayName("una ficha se guarda 10 minutos y su copia va a redes_copia_detalle, no a redes_copia")
    void ficha() {
        AtomicInteger lecturas = new AtomicInteger();
        cache.ficha("ficha:ig:M1", false, FichaInstagram.class, () -> {
            lecturas.incrementAndGet();
            return FichaPublicacionTest.reel();
        });
        cache.ficha("ficha:ig:M1", false, FichaInstagram.class, FichaPublicacionTest::reel);
        assertThat(lecturas).hasValue(1);

        assertThat(tablaDetalle).containsKey("ficha:ig:M1");
        assertThat(tabla).doesNotContainKey("ficha:ig:M1");
        assertThat(tablaDetalle.get("ficha:ig:M1").getDatos()).contains("renaser.prueba");

        cache.ficha("ficha:ig:M1", true, FichaInstagram.class, () -> {
            lecturas.incrementAndGet();
            return FichaPublicacionTest.reel();
        });
        assertThat(lecturas).as("«Actualizar» pregunta de nuevo").hasValue(2);
    }

    @Test
    @DisplayName("si Meta falla, la última ficha buena, marcada como copia y con el motivo")
    void fichaCopia() {
        FichaFacebook buena = cache.ficha("ficha:fb:111_222", false, FichaFacebook.class, FichaPublicacionTest::video);
        reloj.avanzar(Duration.ofMinutes(30));

        FichaFacebook copia = cache.ficha("ficha:fb:111_222", false, FichaFacebook.class, () -> {
            throw new FalloMeta.NoDisponible("Meta no respondió");
        });

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("Meta no respondió");
        assertThat(copia.generadoEn()).isEqualTo(buena.generadoEn());
        assertThat(copia.resumen()).isEqualTo(buena.resumen());
    }

    @Test
    @DisplayName("una ficha con cifras caídas no pisa la copia completa, pero sí se guarda si no había ninguna")
    void fichaParcial() {
        cache.ficha("ficha:ig:M1", false, FichaInstagram.class, FichaPublicacionTest::reel);
        String completa = tablaDetalle.get("ficha:ig:M1").getDatos();

        FichaInstagram parcial = cache.ficha("ficha:ig:M1", true, FichaInstagram.class, () -> parcial());
        assertThat(parcial.tieneFalloMeta()).as("la consola ve lo que Meta dio").isTrue();
        assertThat(tablaDetalle.get("ficha:ig:M1").getDatos()).as("la copia sigue siendo la completa").isEqualTo(completa);

        cache.ficha("ficha:ig:M2", false, FichaInstagram.class, () -> parcial());
        assertThat(tablaDetalle).as("sin copia, la parcial es mejor que nada").containsKey("ficha:ig:M2");
    }

    private static FichaInstagram parcial() {
        FichaInstagram r = FichaPublicacionTest.reel();
        return new FichaInstagram(r.generadoEn(), false, null, r.red(), r.id(), r.igId(), r.usuario(), r.tipo(),
                r.publicadaEn(), r.enlace(), r.texto(), r.medios(),
                new ResumenInstagram(Cifra.noDisponible(Motivo.FALLO_META, "Meta no respondió"),
                        Cifra.noDisponible(Motivo.FALLO_META, "Meta no respondió"), Cifra.de(1),
                        Cifra.noDisponible(Motivo.TIPO), Cifra.noDisponible(Motivo.TIPO), Cifra.de(140)),
                r.interacciones(), r.perfil(), r.reproduccion(), r.avisos());
    }

    @Test
    @DisplayName("una publicación que ya no existe no tiene copia que valga, y la clave de una ficha se comprueba")
    void fichaNoExiste() {
        cache.ficha("ficha:ig:M1", false, FichaInstagram.class, FichaPublicacionTest::reel);

        assertThatThrownBy(() -> cache.ficha("ficha:ig:M1", true, FichaInstagram.class, () -> {
            throw new PublicacionNoExiste();
        })).isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> cache.ficha("resumen:1:30", false, FichaInstagram.class, FichaPublicacionTest::reel))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("al empezar un cálculo nuevo se quitan de la memoria las entradas caducadas")
    void limpieza() {
        cache.ficha("ficha:ig:M1", false, FichaInstagram.class, FichaPublicacionTest::reel);
        cache.ficha("ficha:ig:M2", false, FichaInstagram.class, FichaPublicacionTest::reel);
        cache.cuentas(false);
        assertThat(cache.enMemoria()).isEqualTo(3);

        reloj.avanzar(Duration.ofMinutes(5));
        cache.ficha("ficha:ig:M3", false, FichaInstagram.class, FichaPublicacionTest::reel);
        assertThat(cache.enMemoria()).as("todavía valen").isEqualTo(4);

        reloj.avanzar(Duration.ofMinutes(6));
        cache.ficha("ficha:ig:M4", false, FichaInstagram.class, FichaPublicacionTest::reel);
        assertThat(cache.enMemoria()).as("quedan M3 (de hace 6 min) y M4").isEqualTo(2);
    }
}
