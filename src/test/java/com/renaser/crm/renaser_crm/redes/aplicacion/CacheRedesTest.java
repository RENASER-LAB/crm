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

import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedes;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedesRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.json.JsonMapper;

/** La caché de 10 minutos y la copia guardada (specs/006, T010), con un reloj que se mueve a mano. */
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
    private final CacheRedes cache = new CacheRedes(new ResumenesDeCuenta(lector, reloj), lector, repositorio(),
            JsonMapper.builder().build(), reloj);

    /** La tabla redes_copia en memoria. */
    private CopiaRedesRepository repositorio() {
        CopiaRedesRepository repo = mock(CopiaRedesRepository.class);
        when(repo.save(any(CopiaRedes.class))).thenAnswer(i -> {
            CopiaRedes c = i.getArgument(0);
            tabla.put(c.getClave(), c);
            return c;
        });
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tabla.get((String) i.getArgument(0))));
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
}
