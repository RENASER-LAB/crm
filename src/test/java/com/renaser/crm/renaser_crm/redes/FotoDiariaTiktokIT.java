package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.TiktokDePrueba.scopesDe;
import static com.renaser.crm.renaser_crm.redes.TiktokDePrueba.stateDe;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok.Vuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.FotoDiariaTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.FotoDiariaTiktok.Resultado;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideoRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideoRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * La foto diaria de TikTok sobre H2 (specs/007, T035 y T036, research R6), con el falso: una por cuenta y día que
 * se sustituye, los 40 vídeos, nada sin conexión, el reintento tras un fallo, la foto al conectar, y la tarea
 * programada en la hora de Lima. En las pruebas, {@code foto-cron: "-"}: se llama a mano.
 */
class FotoDiariaTiktokIT extends PruebaDeIntegracion {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    @Autowired
    private FotoDiariaTiktok foto;

    @Autowired
    private ConexionesTiktok conexiones;

    @Autowired
    private ImplementacionTiktok implementacion;

    @Autowired
    private TiktokConexionRepository repositorioConexiones;

    @Autowired
    private TiktokFotoCuentaRepository fotosCuenta;

    @Autowired
    private TiktokFotoVideoRepository fotosVideo;

    @Autowired
    private TiktokVideoRepository videos;

    @Autowired
    private CifradoDeTokens cifrado;

    @Autowired
    private EstadosDeVuelta estados;

    @Autowired
    private AuditoriaService auditoria;

    @Autowired
    private TiktokProperties propiedades;

    @Autowired
    private PlatformTransactionManager transacciones;

    private TiktokFalso falso;
    private LocalDate hoy;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso = (TiktokFalso) implementacion;
        falso.simular(Fallo.NINGUNO);
        hoy = LocalDate.now(reloj.withZone(LIMA));
    }

    private void conectar(ConexionesTiktok servicio) {
        String url = servicio.iniciar("Ana");
        servicio.conectar(new Vuelta(stateDe(url), TiktokFalso.CODIGO, scopesDe(url), null));
    }

    private long filas(String tabla, LocalDate dia) {
        return jdbc.sql("select count(*) from crm." + tabla + " where dia = :dia").param("dia", dia)
                .query(Long.class).single();
    }

    @Test
    @DisplayName("sin conexión no hace nada: tomarSiFalta dice SIN_CONEXION y tomar lanza SinConexion")
    void sinConexion() {
        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.SIN_CONEXION);
        assertThatThrownBy(foto::tomar).isInstanceOf(FalloTiktok.SinConexion.class);
        assertThat(fotosCuenta.count()).isZero();
    }

    @Test
    @DisplayName("la de hoy: la cuenta con sus cifras y los 40 vídeos con los suyos; si ya está, YA_HABIA")
    void laDeHoy() {
        conectar(conexiones);
        var perfil = conexiones.leerPerfil();

        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.TOMADA);

        TiktokFotoCuenta deHoy = fotosCuenta.findByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy).orElseThrow();
        assertThat(deHoy.getSeguidores()).isEqualTo(perfil.seguidores());
        assertThat(deHoy.getSeguidos()).isEqualTo(perfil.seguidos());
        assertThat(deHoy.getMeGusta()).isEqualTo(perfil.meGusta());
        assertThat(deHoy.getVideos()).isEqualTo(perfil.videos());
        assertThat(deHoy.getUsuario()).isEqualTo(TiktokFalso.USUARIO);
        assertThat(filas("redes_tiktok_foto_video", hoy)).isEqualTo(40);
        assertThat(videos.count()).isEqualTo(40);
        assertThat(fotosVideo.findByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy))
                .allSatisfy(f -> assertThat(f.getVistas()).isNotNull());

        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.YA_HABIA);
    }

    @Test
    @DisplayName("repetirla el mismo día la sustituye: una sola fila por cuenta y día")
    void sustituye() {
        conectar(conexiones);
        fotosCuenta.save(new TiktokFotoCuenta(TiktokFalso.OPEN_ID, hoy, 1L, 1L, 1L, 1L, "viejo", "Viejo",
                reloj.instant().minus(Duration.ofHours(2))));

        assertThat(foto.tomar()).isEqualTo(hoy);
        foto.tomar();

        assertThat(filas("redes_tiktok_foto_cuenta", hoy)).isEqualTo(1);
        assertThat(filas("redes_tiktok_foto_video", hoy)).isEqualTo(40);
        TiktokFotoCuenta deHoy = fotosCuenta.findByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy).orElseThrow();
        assertThat(deHoy.getSeguidores()).isGreaterThan(1L);
        assertThat(deHoy.getUsuario()).isEqualTo(TiktokFalso.USUARIO);
    }

    @Test
    @DisplayName("una cifra que TikTok no da se guarda nula, nunca 0")
    void nulosSeGuardanNulos() {
        TiktokDePrueba tiktok = new TiktokDePrueba(falso);
        tiktok.perfilSinCifras = true;
        ConexionesTiktok servicio = tiktok.conexiones(repositorioConexiones, fotosCuenta, cifrado, estados, auditoria,
                propiedades, transacciones, reloj);
        FotoDiariaTiktok propia = new FotoDiariaTiktok(servicio, repositorioConexiones, fotosCuenta, fotosVideo, videos,
                transacciones, reloj);
        conectar(servicio);

        propia.tomar();

        TiktokFotoCuenta deHoy = fotosCuenta.findByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy).orElseThrow();
        assertThat(deHoy.getSeguidores()).isNull();
        assertThat(deHoy.getSeguidos()).isNull();
        assertThat(deHoy.getMeGusta()).isNull();
        assertThat(deHoy.getVideos()).isNull();
    }

    @Test
    @DisplayName("si TikTok falla, FALLO y nada guardado; la pasada siguiente la toma")
    void reintento() {
        conectar(conexiones);
        falso.simular(Fallo.CAIDO);

        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.FALLO);
        assertThat(fotosCuenta.count()).isZero();
        assertThat(videos.count()).isZero();

        falso.simular(Fallo.NINGUNO);
        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.TOMADA);
    }

    @Test
    @DisplayName("con la conexión para reconectar no la toma")
    void reconectar() {
        conectar(conexiones);
        jdbc.sql("update crm.redes_tiktok_conexion set estado = 'RECONECTAR', motivo = 'x'").update();

        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.SIN_CONEXION);
        assertThat(fotosCuenta.count()).isZero();
    }

    @Test
    @DisplayName("renueva antes si al permiso le quedan menos de 10 minutos")
    void renuevaAntes() {
        conectar(conexiones);
        jdbc.sql("update crm.redes_tiktok_conexion set acceso_vence_en = :vence")
                .param("vence", Timestamp.from(reloj.instant().plus(Duration.ofMinutes(3)))).update();

        assertThat(foto.tomarSiFalta()).isEqualTo(Resultado.TOMADA);

        assertThat(repositorioConexiones.findByVigenteTrue().orElseThrow().getRenovadaEn()).isNotNull();
    }

    @Test
    @DisplayName("al conectar desde la consola se toma la del día (la vuelta llama a tomarSiFalta)")
    void alConectar() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");

        assertThat(fotosCuenta.existsByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy)).isTrue();
        assertThat(filas("redes_tiktok_foto_video", hoy)).isEqualTo(40);
    }

    @Test
    @DisplayName("la tarea programada: cron de la configuración, en la hora de Lima; vacío vale cada hora de 06 a 23")
    void tareaProgramada() throws NoSuchMethodException {
        Method programada = FotoDiariaTiktok.class.getMethod("programada");
        Scheduled tarea = programada.getAnnotation(Scheduled.class);

        assertThat(tarea.zone()).isEqualTo("America/Lima");
        assertThat(tarea.cron()).contains("renaser.redes.tiktok.foto-cron");
        assertThat(FotoDiariaTiktok.cron(null)).isEqualTo("0 0 6-23 * * *");
        assertThat(FotoDiariaTiktok.cron("  ")).isEqualTo("0 0 6-23 * * *");
        assertThat(FotoDiariaTiktok.cron("-")).isEqualTo("-");
        assertThat(FotoDiariaTiktok.cron(" 0 30 7 * * * ")).isEqualTo("0 30 7 * * *");
    }

    @Test
    @DisplayName("la tarea programada no lanza aunque no haya conexión")
    void programadaSinConexion() {
        foto.programada();
        assertThat(fotosCuenta.count()).isZero();
    }
}
