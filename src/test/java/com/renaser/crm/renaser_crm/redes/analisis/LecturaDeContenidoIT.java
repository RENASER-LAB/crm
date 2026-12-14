package com.renaser.crm.renaser_crm.redes.analisis;

import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.FB_DOS;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.FB_UNO;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_EN_SILENCIO;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_GRANDE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.AlmacenDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.CuentaGuardada;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.EstadoLectura;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LanzarLectura;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LeerCuentas;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LecturaDiaria;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.CuentaDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.PublicacionLeida;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Origen;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.RegistroDeLecturas;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Cifras;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;

/**
 * La lectura de Meta sobre H2 con el lector falso (spec 050, T2): se guarda cuenta por cuenta y solo si se leyó entera, una
 * lectura a la vez, una cuenta que falla conserva su última lectura, la cuota detiene y la próxima pasada sigue (FR-007 a
 * FR-011; AC-09, AC-10 y AC-11).
 */
class LecturaDeContenidoIT extends PruebaDeIntegracion {

    @Autowired
    private LeerCuentas leer;
    @Autowired
    private LecturaDiaria diaria;
    @Autowired
    private LanzarLectura lanzar;
    @Autowired
    private RegistroDeLecturas lecturas;
    @Autowired
    private AlmacenDeContenido almacen;
    @Autowired
    private LectorDeContenidoFalso falso;
    @Autowired
    private com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedes cache;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso.restablecer();
    }

    private UUID abrir() {
        return lecturas.iniciar(Origen.A_PEDIDO, reloj.instant()).orElseThrow();
    }

    private long contar(String tabla) {
        return jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single();
    }

    private CuentaGuardada cuenta(Red red, String id) {
        return almacen.cuenta(red, id).orElseThrow();
    }

    @Test
    @DisplayName("«Actualizar ahora» lee las 5 cuentas enteras: 40 publicaciones en la grande, con sus cifras y sus seguidores")
    void leeTodo() {
        EstadoLectura estado = leer.leer(abrir(), false);

        assertThat(estado).isEqualTo(EstadoLectura.COMPLETA);
        assertThat(almacen.cuentas(null)).hasSize(5);
        assertThat(almacen.publicaciones(Red.INSTAGRAM, IG_GRANDE)).hasSize(40);
        assertThat(cuenta(Red.INSTAGRAM, IG_GRANDE).seguidores()).isEqualTo(5_200L);
        assertThat(lecturas.ultimaCompleta()).isPresent();
        assertThat(lecturas.hayEnCurso(reloj.instant())).isFalse();
    }

    @Test
    @DisplayName("lo que Meta no dio se guarda nulo y se lee nulo: el video sin alcance no es un cero")
    void nuloEsNulo() {
        leer.leer(abrir(), false);

        var sinAlcance = almacen.publicaciones(Red.FACEBOOK, FB_UNO).stream()
                .filter(p -> p.id().equals(LectorDeContenidoFalso.VIDEO_SIN_ALCANCE)).findFirst().orElseThrow();
        assertThat(sinAlcance.cifras().alcance()).isNull();
        assertThat(sinAlcance.cifras().vistas()).isNull();
        assertThat(sinAlcance.cifras().compartidos()).isNotNull();
        assertThat(jdbc.sql("select count(*) from crm.analisis_foto_publicacion where alcance = 0").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("AC-11: dos lecturas en días distintos dejan las cifras de los dos días; repetir el mismo día no duplica")
    void historiaDiaria() {
        Instant hoy = Instant.parse("2026-12-14T17:00:00Z");
        Instant manana = hoy.plus(1, ChronoUnit.DAYS);
        for (Instant dia : List.of(hoy, hoy, manana)) {
            Clock reloj = Clock.fixed(dia, ZoneOffset.UTC);
            new LeerCuentas(new LectorDeContenidoFalso(reloj), lecturas, almacen, reloj, cache).leer(abrir(), false);
        }

        String id = almacen.publicaciones(Red.INSTAGRAM, IG_GRANDE).getFirst().id();
        List<LocalDate> dias = jdbc.sql("select dia from crm.analisis_foto_publicacion where red = 'INSTAGRAM' and cuenta_id = :c"
                + " and publicacion_id = :p order by dia").param("c", IG_GRANDE).param("p", id)
                .query(LocalDate.class).list();
        // La de «mañana» es del 15; las dos del 14 son una sola fila.
        assertThat(dias).containsExactly(LocalDate.parse("2026-12-14"), LocalDate.parse("2026-12-15"));
        assertThat(jdbc.sql("select count(*) from crm.analisis_foto_cuenta where cuenta_id = :c").param("c", IG_GRANDE)
                .query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("AC-09: una cuenta que falla conserva su última lectura y queda con su fallo; las demás se actualizan")
    void unaCuentaFalla() {
        leer.leer(abrir(), false);
        Instant primera = cuenta(Red.INSTAGRAM, IG_EN_SILENCIO).ultimaCompleta();
        int antes = almacen.publicaciones(Red.INSTAGRAM, IG_EN_SILENCIO).size();

        falso.fallarEn(IG_EN_SILENCIO);
        EstadoLectura estado = leer.leer(abrir(), false);

        assertThat(estado).isEqualTo(EstadoLectura.PARCIAL);
        CuentaGuardada fallida = cuenta(Red.INSTAGRAM, IG_EN_SILENCIO);
        assertThat(fallida.ultimaCompleta()).isEqualTo(primera);
        assertThat(fallida.ultimoFalloEn()).isNotNull();
        assertThat(fallida.ultimoFalloMotivo()).isNotBlank();
        assertThat(almacen.publicaciones(Red.INSTAGRAM, IG_EN_SILENCIO)).hasSize(antes);
        assertThat(cuenta(Red.INSTAGRAM, IG_GRANDE).ultimaCompleta()).isAfter(primera);
        assertThat(cuenta(Red.INSTAGRAM, IG_GRANDE).ultimoFalloEn()).isNull();
        // «Ya no está» no se confunde con «falló»: las publicaciones de la cuenta que falló siguen estando.
        assertThat(almacen.publicaciones(Red.INSTAGRAM, IG_EN_SILENCIO)).noneMatch(p -> p.yaNoEsta());

        falso.restablecer();
        leer.leer(abrir(), false);
        assertThat(cuenta(Red.INSTAGRAM, IG_EN_SILENCIO).ultimoFalloEn()).isNull();
    }

    @Test
    @DisplayName("una cuenta solo se guarda si se leyó entera: si falla a la mitad, no queda nada de ella")
    void atomica() {
        CuentaDeContenido cuenta = new CuentaDeContenido(Red.INSTAGRAM, "atomica", "@atomica", 10L, true);
        PublicacionLeida buena = new PublicacionLeida("a1", TipoDePublicacion.REEL, reloj.instant(), "texto", null, null,
                Cifras.vacias());
        PublicacionLeida rota = new PublicacionLeida("a2", TipoDePublicacion.REEL, null, "texto", null, null, Cifras.vacias());

        assertThatThrownBy(() -> almacen.guardarCuenta(cuenta, List.of(buena, rota), LocalDate.parse("2026-12-14"), reloj.instant()))
                .isInstanceOf(RuntimeException.class);

        assertThat(contar("analisis_cuenta")).isZero();
        assertThat(contar("analisis_publicacion")).isZero();
        assertThat(contar("analisis_foto_publicacion")).isZero();
        assertThat(contar("analisis_foto_cuenta")).isZero();
    }

    @Test
    @DisplayName("nunca corren dos lecturas: la segunda dice «lectura_en_curso»")
    void unaALaVez() {
        UUID primera = abrir();

        assertThat(lecturas.iniciar(Origen.A_PEDIDO, reloj.instant())).isEmpty();
        assertThat(lecturas.hayEnCurso(reloj.instant())).isTrue();
        assertThatThrownBy(lanzar::lanzar).isInstanceOfSatisfying(RechazoConCodigoException.class,
                e -> assertThat(e.getCodigo()).isEqualTo("lectura_en_curso"));

        leer.leer(primera, false);
        assertThat(lecturas.iniciar(Origen.A_PEDIDO, reloj.instant())).isPresent();
    }

    @Test
    @DisplayName("una lectura en curso de más de 60 minutos se da por interrumpida y deja abrir otra")
    void interrumpida() {
        jdbc.sql("insert into crm.analisis_lectura (id, inicio, estado, origen, en_curso) values (:id, :inicio, 'EN_CURSO', 'PROGRAMADA', true)")
                .param("id", UUID.randomUUID()).param("inicio", Timestamp.from(reloj.instant().minus(2, ChronoUnit.HOURS))).update();

        assertThat(lecturas.hayEnCurso(reloj.instant())).isFalse();
        assertThat(lecturas.iniciar(Origen.A_PEDIDO, reloj.instant())).isPresent();
        assertThat(jdbc.sql("select count(*) from crm.analisis_lectura where estado = 'FALLIDA'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("«Actualizar ahora» lee y devuelve el id de la lectura")
    void lanzarLee() {
        UUID id = lanzar.lanzar();

        assertThat(jdbc.sql("select estado from crm.analisis_lectura where id = :id").param("id", id).query(String.class).single())
                .isEqualTo("COMPLETA");
        assertThat(almacen.cuentas(null)).hasSize(5);
    }

    @Test
    @DisplayName("FR-011: si Meta limita el uso, la lectura se detiene y la siguiente pasada sigue con las cuentas que faltan")
    void cuotaDetieneYSigue() {
        falso.limitarEn(FB_UNO);
        assertThat(diaria.correr()).isEqualTo(LecturaDiaria.Resultado.LEIDA);

        // Las tres de Instagram quedaron leídas; la página que limitó y la que venía después, no.
        assertThat(estadoDeLaUltimaLectura()).isEqualTo("PARCIAL");
        assertThat(almacen.cuentas(null)).extracting(CuentaGuardada::id).contains(IG_GRANDE, IG_EN_SILENCIO, FB_UNO);
        assertThat(almacen.cuentas(null)).extracting(CuentaGuardada::id).doesNotContain(FB_DOS);
        Instant leidaAntes = cuenta(Red.INSTAGRAM, IG_GRANDE).ultimaCompleta();

        falso.restablecer();
        int llamadasAntes = falso.llamadas();
        assertThat(diaria.correr()).isEqualTo(LecturaDiaria.Resultado.LEIDA);

        assertThat(estadoDeLaUltimaLectura()).isEqualTo("COMPLETA");
        assertThat(cuenta(Red.INSTAGRAM, IG_GRANDE).ultimaCompleta()).isEqualTo(leidaAntes);
        assertThat(almacen.cuentas(null)).extracting(CuentaGuardada::id).contains(FB_DOS);
        // Una llamada a cuentas() y la lectura de las dos páginas; Instagram no se volvió a pedir.
        assertThat(falso.llamadas() - llamadasAntes).isEqualTo(3);
        assertThat(diaria.correr()).isEqualTo(LecturaDiaria.Resultado.YA_HABIA);
    }

    @Test
    @DisplayName("si la clave no sirve, la lectura queda fallida y no se siguen gastando llamadas")
    void claveInvalida() {
        falso.simularClaveInvalida(true);

        assertThat(leer.leer(abrir(), false)).isEqualTo(EstadoLectura.FALLIDA);
        assertThat(contar("analisis_cuenta")).isZero();
    }

    @Test
    @DisplayName("el cron vacío vale el de por defecto, y «-» la apaga")
    void cronPorDefecto() {
        assertThat(AnalisisProperties.cron("")).isEqualTo("0 0 6-23 * * *");
        assertThat(AnalisisProperties.cron(null)).isEqualTo("0 0 6-23 * * *");
        assertThat(AnalisisProperties.cron("-")).isEqualTo("-");
    }

    private String estadoDeLaUltimaLectura() {
        return jdbc.sql("select estado from crm.analisis_lectura order by inicio desc, id desc limit 1").query(String.class).single();
    }
}
