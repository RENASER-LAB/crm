package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion.Estado;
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
 * La migración de TikTok (V27, provisional) sobre H2, y sus entidades (specs/007, T011 y T012): las
 * restricciones caen aquí antes que en producción. Ningún valor es real: el {@code open_id} y los
 * permisos «cifrados» son inventados.
 */
class MigracionTiktokIT extends PruebaDeIntegracion {

    private static final String OPEN_ID = "open-id-de-prueba";
    private static final String OTRO_OPEN_ID = "otro-open-id-de-prueba";
    private static final String ACCESO_CIFRADO = "v1:ACCESO-CIFRADO-DE-PRUEBA";
    private static final String RENOVACION_CIFRADA = "v1:RENOVACION-CIFRADA-DE-PRUEBA";
    private static final String PERMISOS = "user.info.basic,user.info.profile,user.info.stats,video.list";

    @Autowired
    private TiktokConexionRepository conexiones;

    @Autowired
    private TiktokVideoRepository videos;

    @Autowired
    private TiktokFotoCuentaRepository fotosCuenta;

    @Autowired
    private TiktokFotoVideoRepository fotosVideo;

    @Autowired
    private CifradoDeTokens cifrado;

    private Timestamp ahora;
    private Instant instante;

    @BeforeEach
    void preparar() {
        // La base guarda microsegundos: con milisegundos, lo leído es igual a lo guardado.
        instante = reloj.instant().truncatedTo(ChronoUnit.MILLIS);
        ahora = Timestamp.from(instante);
    }

    /** Una conexión con lo mínimo, en el estado y con los valores que diga cada prueba. */
    private int insertarConexion(String estado, Boolean vigente, String acceso, String renovacion) {
        return jdbc.sql("""
                insert into crm.redes_tiktok_conexion (id, open_id, permisos, acceso_cifrado, renovacion_cifrada,
                    estado, vigente, conectada_por, conectada_en)
                values (:id, :openId, :permisos, :acceso, :renovacion, :estado, :vigente, 'consola:prueba', :ahora)
                """)
                .param("id", Uuid7.nuevo())
                .param("openId", OPEN_ID)
                .param("permisos", PERMISOS)
                .param("acceso", acceso)
                .param("renovacion", renovacion)
                .param("estado", estado)
                .param("vigente", vigente)
                .param("ahora", ahora)
                .update();
    }

    private PermisosCifrados cifrados() {
        return new PermisosCifrados(ACCESO_CIFRADO, instante.plus(Duration.ofHours(24)), RENOVACION_CIFRADA,
                instante.plus(Duration.ofDays(365)));
    }

    // ------------------------------------------------------------------ T011: la migración

    @Test
    @DisplayName("las cuatro tablas existen y empiezan vacías")
    void tablas() {
        for (String tabla : List.of("redes_tiktok_conexion", "redes_tiktok_video", "redes_tiktok_foto_cuenta",
                "redes_tiktok_foto_video")) {
            assertThat(jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single()).as(tabla).isZero();
        }
    }

    @Test
    @DisplayName("el estado solo admite ACTIVA, RECONECTAR o DESCONECTADA")
    void estado() {
        assertThat(insertarConexion("ACTIVA", true, ACCESO_CIFRADO, RENOVACION_CIFRADA)).isEqualTo(1);

        assertThatThrownBy(() -> insertarConexion("PAUSADA", null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("una conexión desconectada no guarda ningún permiso (FR-006)")
    void permisosBorrados() {
        assertThat(insertarConexion("DESCONECTADA", null, null, null)).isEqualTo(1);

        assertThatThrownBy(() -> insertarConexion("DESCONECTADA", null, ACCESO_CIFRADO, null))
                .as("con el de acceso").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarConexion("DESCONECTADA", null, null, RENOVACION_CIFRADA))
                .as("con el de renovación").isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("como mucho una conexión no desconectada; las desconectadas no cuentan")
    void unaSolaVigente() {
        assertThat(insertarConexion("DESCONECTADA", null, null, null)).isEqualTo(1);
        assertThat(insertarConexion("DESCONECTADA", null, null, null)).isEqualTo(1);
        assertThat(insertarConexion("ACTIVA", true, ACCESO_CIFRADO, RENOVACION_CIFRADA)).isEqualTo(1);

        assertThatThrownBy(() -> insertarConexion("RECONECTAR", true, ACCESO_CIFRADO, RENOVACION_CIFRADA))
                .as("una segunda vigente").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarConexion("ACTIVA", true, ACCESO_CIFRADO, RENOVACION_CIFRADA))
                .as("otra activa").isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("«vigente» y el estado no pueden contradecirse: así no se esquiva la regla de una sola")
    void vigenteCoherente() {
        assertThatThrownBy(() -> insertarConexion("ACTIVA", null, ACCESO_CIFRADO, RENOVACION_CIFRADA))
                .as("activa sin vigente").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarConexion("DESCONECTADA", true, null, null))
                .as("desconectada vigente").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarConexion("ACTIVA", false, ACCESO_CIFRADO, RENOVACION_CIFRADA))
                .as("vigente en false").isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("una foto por cuenta y día, y la de un vídeo necesita su vídeo")
    void fotos() {
        String fotoCuenta = "insert into crm.redes_tiktok_foto_cuenta (open_id, dia, tomada_en) values (:o, :d, :a)";
        LocalDate hoy = LocalDate.of(2026, 10, 13);
        assertThat(jdbc.sql(fotoCuenta).param("o", OPEN_ID).param("d", hoy).param("a", ahora).update()).isEqualTo(1);
        assertThat(jdbc.sql(fotoCuenta).param("o", OTRO_OPEN_ID).param("d", hoy).param("a", ahora).update()).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.sql(fotoCuenta).param("o", OPEN_ID).param("d", hoy).param("a", ahora).update())
                .as("dos el mismo día").isInstanceOf(DataIntegrityViolationException.class);

        String fotoVideo = "insert into crm.redes_tiktok_foto_video (open_id, video_id, dia, tomada_en) values (:o, :v, :d, :a)";
        assertThatThrownBy(() -> jdbc.sql(fotoVideo).param("o", OPEN_ID).param("v", "7000000000000000001")
                .param("d", hoy).param("a", ahora).update())
                .as("sin su vídeo").isInstanceOf(DataIntegrityViolationException.class);
    }

    // ------------------------------------------------------------------ T012: las entidades

    @Test
    @DisplayName("una conexión se guarda y se lee vigente, sin los permisos en su texto")
    void conexion() {
        UUID id = Uuid7.nuevo(reloj);
        TiktokConexion nueva = new TiktokConexion(id, OPEN_ID, PERMISOS, cifrados(), "consola:Ana", instante);
        nueva.ponerCuenta("renaser_demo", "Renaser Demo");
        conexiones.save(nueva);

        TiktokConexion leida = conexiones.findByVigenteTrue().orElseThrow();
        assertThat(leida.getId()).isEqualTo(id);
        assertThat(leida.getOpenId()).isEqualTo(OPEN_ID);
        assertThat(leida.getUsuario()).isEqualTo("renaser_demo");
        assertThat(leida.getNombre()).isEqualTo("Renaser Demo");
        assertThat(leida.getPermisos()).isEqualTo(PERMISOS);
        assertThat(leida.getEstado()).isEqualTo(Estado.ACTIVA);
        assertThat(leida.getAccesoCifrado()).isEqualTo(ACCESO_CIFRADO);
        assertThat(leida.getRenovacionCifrada()).isEqualTo(RENOVACION_CIFRADA);
        assertThat(leida.getAccesoVenceEn()).isEqualTo(instante.plus(Duration.ofHours(24)));
        assertThat(leida.getConectadaPor()).isEqualTo("consola:Ana");
        assertThat(leida.getRenovadaEn()).isNull();
        assertThat(leida.toString()).doesNotContain(ACCESO_CIFRADO).doesNotContain(RENOVACION_CIFRADA)
                .doesNotContain(OPEN_ID);
        assertThat(cifrados().toString()).doesNotContain(ACCESO_CIFRADO).doesNotContain(RENOVACION_CIFRADA);
    }

    @Test
    @DisplayName("los permisos se guardan cifrados con AES-256-GCM: en la fila no aparece ninguno en claro (FR-003)")
    void permisosCifradosEnLaBase() {
        String acceso = "ACCESO-DE-PRUEBA-456";
        String renovacion = "RENOVACION-DE-PRUEBA-789";
        UUID id = Uuid7.nuevo(reloj);
        conexiones.save(new TiktokConexion(id, OPEN_ID, PERMISOS, new PermisosCifrados(cifrado.cifrar(acceso, OPEN_ID),
                instante.plus(Duration.ofHours(24)), cifrado.cifrar(renovacion, OPEN_ID), instante.plus(Duration.ofDays(365))),
                "consola:Ana", instante));

        String fila = jdbc.sql("select * from crm.redes_tiktok_conexion where id = :id").param("id", id)
                .query().singleRow().toString();
        assertThat(fila).doesNotContain(acceso).doesNotContain(renovacion).contains("v1:");

        TiktokConexion leida = conexiones.findById(id).orElseThrow();
        assertThat(cifrado.descifrar(leida.getAccesoCifrado(), OPEN_ID)).isEqualTo(acceso);
        assertThat(cifrado.descifrar(leida.getRenovacionCifrada(), OPEN_ID)).isEqualTo(renovacion);
        assertThat(leida.toString()).doesNotContain(acceso).doesNotContain(renovacion)
                .doesNotContain(leida.getAccesoCifrado());
    }

    @Test
    @DisplayName("renovar, pedir reconectar y desconectar quedan guardados; desconectada, sale de la vigente")
    void transiciones() {
        conexiones.save(new TiktokConexion(Uuid7.nuevo(reloj), OPEN_ID, PERMISOS, cifrados(), "consola:Ana", instante));

        TiktokConexion conexion = conexiones.findByVigenteTrue().orElseThrow();
        PermisosCifrados rotados = new PermisosCifrados("v1:OTRO-ACCESO", instante.plus(Duration.ofHours(48)),
                "v1:OTRA-RENOVACION", instante.plus(Duration.ofDays(400)));
        conexion.renovar(rotados, instante.plusSeconds(60));
        conexiones.save(conexion);
        conexion = conexiones.findByVigenteTrue().orElseThrow();
        assertThat(conexion.getRenovacionCifrada()).as("el de renovación nuevo").isEqualTo("v1:OTRA-RENOVACION");
        assertThat(conexion.getRenovadaEn()).isEqualTo(instante.plusSeconds(60));

        conexion.pedirReconectar("TikTok rechazó la renovación.");
        conexiones.save(conexion);
        conexion = conexiones.findByVigenteTrue().orElseThrow();
        assertThat(conexion.getEstado()).isEqualTo(Estado.RECONECTAR);
        assertThat(conexion.getMotivo()).isEqualTo("TikTok rechazó la renovación.");

        conexion.reconectar(PERMISOS, cifrados(), "consola:Luis", instante.plusSeconds(120));
        conexiones.save(conexion);
        conexion = conexiones.findByVigenteTrue().orElseThrow();
        assertThat(conexion.getEstado()).isEqualTo(Estado.ACTIVA);
        assertThat(conexion.getMotivo()).isNull();
        assertThat(conexion.getConectadaPor()).isEqualTo("consola:Luis");

        conexion.desconectar("consola:Luis", instante.plusSeconds(180));
        conexiones.save(conexion);
        assertThat(conexiones.findByVigenteTrue()).isEmpty();
        TiktokConexion desconectada = conexiones.findById(conexion.getId()).orElseThrow();
        assertThat(desconectada.getEstado()).isEqualTo(Estado.DESCONECTADA);
        assertThat(desconectada.getAccesoCifrado()).isNull();
        assertThat(desconectada.getRenovacionCifrada()).isNull();
        assertThat(desconectada.getDesconectadaPor()).isEqualTo("consola:Luis");

        // Con la anterior desconectada, cabe otra vigente.
        conexiones.save(new TiktokConexion(Uuid7.nuevo(reloj), OTRO_OPEN_ID, PERMISOS, cifrados(), "consola:Ana",
                instante.plusSeconds(240)));
        assertThat(conexiones.findByVigenteTrue()).get().extracting(TiktokConexion::getOpenId).isEqualTo(OTRO_OPEN_ID);
    }

    @Test
    @DisplayName("la base no deja guardar una segunda conexión vigente por la entidad")
    void segundaVigentePorLaEntidad() {
        conexiones.save(new TiktokConexion(Uuid7.nuevo(reloj), OPEN_ID, PERMISOS, cifrados(), "consola:Ana", instante));

        assertThatThrownBy(() -> conexiones.save(new TiktokConexion(Uuid7.nuevo(reloj), OTRO_OPEN_ID, PERMISOS,
                cifrados(), "consola:Ana", instante)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("un vídeo se guarda, se pone al día y se lee por sus ids")
    void video() {
        Instant publicado = Instant.parse("2026-10-01T15:30:00Z");
        videos.save(new TiktokVideo(OPEN_ID, "7000000000000000001", publicado, "<b>&</b>", 42,
                "https://www.tiktok.com/@renaser_demo/video/7000000000000000001", instante));
        videos.save(new TiktokVideo(OPEN_ID, "7000000000000000002", null, null, null, null, instante));
        videos.save(new TiktokVideo(OPEN_ID, "7000000000000000001", publicado, "Título nuevo", 42, null,
                instante.plusSeconds(60)));

        List<TiktokVideo> leidos = videos.findByOpenIdAndVideoIdIn(OPEN_ID,
                List.of("7000000000000000001", "7000000000000000002", "no-existe"));
        assertThat(leidos).hasSize(2);
        TiktokVideo uno = leidos.stream().filter(v -> v.getVideoId().endsWith("1")).findFirst().orElseThrow();
        assertThat(uno.getTitulo()).as("la última lectura manda").isEqualTo("Título nuevo");
        assertThat(uno.getPublicadoEn()).isEqualTo(publicado);
        assertThat(uno.getDuracionS()).isEqualTo(42);
        assertThat(uno.getVistoEn()).isEqualTo(instante.plusSeconds(60));
        TiktokVideo dos = leidos.stream().filter(v -> v.getVideoId().endsWith("2")).findFirst().orElseThrow();
        assertThat(dos.getTitulo()).isNull();
        assertThat(dos.getDuracionS()).isNull();
    }

    @Test
    @DisplayName("las fotos de la cuenta: la del día, la primera de un periodo, la serie y la última; nulo no es 0")
    void fotosDeLaCuenta() {
        LocalDate d1 = LocalDate.of(2026, 10, 1);
        LocalDate d3 = LocalDate.of(2026, 10, 3);
        LocalDate d7 = LocalDate.of(2026, 10, 7);
        fotosCuenta.save(new TiktokFotoCuenta(OPEN_ID, d1, 12_000L, 180L, 250_000L, 40L, "renaser_demo", "Renaser Demo", instante));
        fotosCuenta.save(new TiktokFotoCuenta(OPEN_ID, d3, 12_020L, null, 250_100L, 41L, "renaser_demo", "Renaser Demo", instante));
        fotosCuenta.save(new TiktokFotoCuenta(OPEN_ID, d7, 12_050L, 181L, 250_400L, 43L, "renaser_demo", "Renaser Demo", instante));
        fotosCuenta.save(new TiktokFotoCuenta(OTRO_OPEN_ID, d7, 5L, 5L, 5L, 5L, null, null, instante));
        // Repetir el mismo día la sustituye.
        fotosCuenta.save(new TiktokFotoCuenta(OPEN_ID, d7, 12_060L, 181L, 250_500L, 43L, "renaser_demo", "Renaser Demo",
                instante.plusSeconds(3600)));

        assertThat(fotosCuenta.count()).isEqualTo(4);
        assertThat(fotosCuenta.findByOpenIdAndDia(OPEN_ID, d7)).get().extracting(TiktokFotoCuenta::getSeguidores)
                .isEqualTo(12_060L);
        assertThat(fotosCuenta.findByOpenIdAndDia(OPEN_ID, d3)).get().extracting(TiktokFotoCuenta::getSeguidos)
                .as("lo que TikTok no dio sigue nulo").isNull();
        assertThat(fotosCuenta.existsByOpenIdAndDia(OPEN_ID, d1)).isTrue();
        assertThat(fotosCuenta.existsByOpenIdAndDia(OPEN_ID, LocalDate.of(2026, 10, 2))).isFalse();
        assertThat(fotosCuenta.findFirstByOpenIdAndDiaGreaterThanEqualOrderByDiaAsc(OPEN_ID, LocalDate.of(2026, 10, 2)))
                .get().extracting(TiktokFotoCuenta::getDia).isEqualTo(d3);
        assertThat(fotosCuenta.findByOpenIdAndDiaBetweenOrderByDiaAsc(OPEN_ID, d1, d7))
                .extracting(TiktokFotoCuenta::getDia).containsExactly(d1, d3, d7);
        assertThat(fotosCuenta.findFirstByOpenIdOrderByDiaDesc(OPEN_ID)).get().extracting(TiktokFotoCuenta::getDia)
                .isEqualTo(d7);
        assertThat(fotosCuenta.findFirstByOpenIdOrderByDiaAsc(OPEN_ID)).get().extracting(TiktokFotoCuenta::getDia)
                .isEqualTo(d1);
    }

    @Test
    @DisplayName("las fotos de los vídeos: las de un día y las de un periodo, y repetir el día la sustituye")
    void fotosDeLosVideos() {
        LocalDate d1 = LocalDate.of(2026, 10, 1);
        LocalDate d2 = LocalDate.of(2026, 10, 2);
        videos.save(new TiktokVideo(OPEN_ID, "v1", null, "Uno", null, null, instante));
        videos.save(new TiktokVideo(OPEN_ID, "v2", null, "Dos", null, null, instante));
        fotosVideo.save(new TiktokFotoVideo(OPEN_ID, "v1", d1, 100L, 10L, 1L, 0L, instante));
        fotosVideo.save(new TiktokFotoVideo(OPEN_ID, "v1", d2, 150L, 12L, 1L, 1L, instante));
        fotosVideo.save(new TiktokFotoVideo(OPEN_ID, "v2", d2, null, 3L, null, null, instante));
        fotosVideo.save(new TiktokFotoVideo(OPEN_ID, "v1", d2, 160L, 12L, 1L, 1L, instante.plusSeconds(3600)));

        assertThat(fotosVideo.count()).isEqualTo(3);
        assertThat(fotosVideo.findByOpenIdAndDia(OPEN_ID, d2)).hasSize(2)
                .anySatisfy(f -> {
                    assertThat(f.getVideoId()).isEqualTo("v1");
                    assertThat(f.getVistas()).isEqualTo(160L);
                })
                .anySatisfy(f -> {
                    assertThat(f.getVideoId()).isEqualTo("v2");
                    assertThat(f.getVistas()).as("nulo, no 0").isNull();
                    assertThat(f.getCompartidos()).isNull();
                });
        assertThat(fotosVideo.findByOpenIdAndDiaBetweenOrderByDiaAsc(OPEN_ID, d1, d2))
                .extracting(TiktokFotoVideo::getDia).containsExactly(d1, d2, d2);
    }
}
