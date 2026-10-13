package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.TiktokDePrueba.scopesDe;
import static com.renaser.crm.renaser_crm.redes.TiktokDePrueba.stateDe;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok.Resultado;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok.Vuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion.Estado;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * La conexión con TikTok sobre H2 (specs/007, T024–T026): conectar, renovar y desconectar, con el falso de la
 * aplicación y, para lo que el falso no sabe (contar renovaciones, que una lectura falle por un permiso), con
 * {@link TiktokDePrueba} por encima. Todo es inventado: la cuenta ficticia y sus permisos los da el falso.
 */
class ConexionesTiktokIT extends PruebaDeIntegracion {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    @Autowired
    private ConexionesTiktok conexiones;

    @Autowired
    private ImplementacionTiktok implementacion;

    @Autowired
    private TiktokConexionRepository repositorio;

    @Autowired
    private TiktokFotoCuentaRepository fotos;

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

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso = (TiktokFalso) implementacion;
        falso.simular(Fallo.NINGUNO);
    }

    private TiktokDePrueba dePrueba() {
        return new TiktokDePrueba(falso);
    }

    private ConexionesTiktok con(TiktokDePrueba tiktok) {
        return tiktok.conexiones(repositorio, fotos, cifrado, estados, auditoria, propiedades, transacciones, reloj);
    }

    /** Lo que hace la consola y después TikTok: pulsar «Conectar» y volver con el código. */
    private Resultado conectar(ConexionesTiktok servicio, String staff) {
        String url = servicio.iniciar(staff);
        return servicio.conectar(new Vuelta(stateDe(url), TiktokFalso.CODIGO, scopesDe(url), null));
    }

    private TiktokConexion vigente() {
        return repositorio.findByVigenteTrue().orElseThrow();
    }

    private List<Map<String, Object>> auditadas(String accion) {
        return jdbc.sql("select actor, entidad, entidad_id, motivo, detalle from crm.auditoria where accion = :accion "
                        + "order by ocurrido_en").param("accion", accion).query().listOfRows();
    }

    /** Al permiso de acceso le quedan 5 minutos: la próxima lectura renueva. */
    private void caducaElAcceso() {
        jdbc.sql("update crm.redes_tiktok_conexion set acceso_vence_en = :vence where vigente = true")
                .param("vence", Timestamp.from(reloj.instant().plus(Duration.ofMinutes(5)))).update();
    }

    private String acceso() {
        TiktokConexion c = vigente();
        return cifrado.descifrar(c.getAccesoCifrado(), c.getOpenId());
    }

    private String renovacion() {
        TiktokConexion c = vigente();
        return cifrado.descifrar(c.getRenovacionCifrada(), c.getOpenId());
    }

    // ------------------------------------------------------------------ conectar (T024)

    @Test
    @DisplayName("conectar: ACTIVA con la cuenta, los cuatro permisos y los dos permisos solo cifrados; audita quién")
    void conectar() {
        assertThat(conectar(conexiones, " Ana ")).isEqualTo(Resultado.CONECTADA);

        TiktokConexion c = vigente();
        assertThat(c.getEstado()).isEqualTo(Estado.ACTIVA);
        assertThat(c.getOpenId()).isEqualTo(TiktokFalso.OPEN_ID);
        assertThat(c.getUsuario()).isEqualTo(TiktokFalso.USUARIO);
        assertThat(c.getNombre()).isEqualTo("Renaser Demo");
        assertThat(c.getPermisos()).isEqualTo("user.info.basic,user.info.profile,user.info.stats,video.list");
        assertThat(c.getConectadaPor()).isEqualTo("consola:Ana");
        assertThat(c.getAccesoCifrado()).startsWith("v1:").doesNotContain("ACCESO-FALSO");
        assertThat(c.getRenovacionCifrada()).startsWith("v1:").doesNotContain("RENOVACION-FALSA");
        assertThat(acceso()).startsWith("ACCESO-FALSO-");
        assertThat(c.getAccesoVenceEn()).isAfter(reloj.instant().plus(Duration.ofHours(23)));
        assertThat(c.getRenovacionVenceEn()).isAfter(reloj.instant().plus(Duration.ofDays(364)));

        List<Map<String, Object>> auditadas = auditadas(Acciones.TIKTOK_CONECTADA);
        assertThat(auditadas).hasSize(1);
        assertThat(auditadas.getFirst()).containsEntry("actor", "consola:Ana")
                .containsEntry("entidad", ConexionesTiktok.ENTIDAD).containsEntry("entidad_id", c.getId())
                .containsEntry("detalle", "{\"usuario\":\"renaser_demo\"}");
        assertThat(String.valueOf(auditadas.getFirst())).doesNotContain(TiktokFalso.OPEN_ID).doesNotContain("ACCESO-");
    }

    @Test
    @DisplayName("la misma cuenta otra vez: la misma fila, ACTIVA, con permisos nuevos y quien reconectó")
    void mismaCuenta() {
        conectar(conexiones, "Ana");
        TiktokConexion antes = vigente();
        String accesoAntes = acceso();
        jdbc.sql("update crm.redes_tiktok_conexion set estado = 'RECONECTAR', motivo = 'x'").update();

        assertThat(conectar(conexiones, "Luis")).isEqualTo(Resultado.CONECTADA);

        TiktokConexion despues = vigente();
        assertThat(despues.getId()).isEqualTo(antes.getId());
        assertThat(despues.getEstado()).isEqualTo(Estado.ACTIVA);
        assertThat(despues.getMotivo()).isNull();
        assertThat(despues.getConectadaPor()).isEqualTo("consola:Luis");
        assertThat(acceso()).isNotEqualTo(accesoAntes);
        assertThat(repositorio.count()).isEqualTo(1);
        assertThat(auditadas(Acciones.TIKTOK_CONECTADA)).hasSize(2);
    }

    @Test
    @DisplayName("otra cuenta: la anterior DESCONECTADA, sin permisos y auditada; la nueva ACTIVA en otra fila")
    void otraCuenta() {
        conectar(conexiones, "Ana");
        TiktokConexion anterior = vigente();

        falso.simular(Fallo.OTRA_CUENTA);
        assertThat(conectar(conexiones, "Luis")).isEqualTo(Resultado.CONECTADA);

        TiktokConexion nueva = vigente();
        assertThat(nueva.getId()).isNotEqualTo(anterior.getId());
        assertThat(nueva.getOpenId()).isEqualTo(TiktokFalso.OTRO_OPEN_ID);
        assertThat(nueva.getUsuario()).isEqualTo(TiktokFalso.OTRO_USUARIO);
        TiktokConexion vieja = repositorio.findById(anterior.getId()).orElseThrow();
        assertThat(vieja.getEstado()).isEqualTo(Estado.DESCONECTADA);
        assertThat(vieja.getAccesoCifrado()).isNull();
        assertThat(vieja.getRenovacionCifrada()).isNull();
        assertThat(vieja.getDesconectadaPor()).isEqualTo("consola:Luis");
        assertThat(auditadas(Acciones.TIKTOK_DESCONECTADA)).singleElement()
                .satisfies(fila -> assertThat(fila).containsEntry("entidad_id", anterior.getId()));
    }

    @Test
    @DisplayName("un state inventado, nulo o ya usado: enlace-caducado y nada se guarda")
    void stateQueNoVale() {
        String url = conexiones.iniciar("Ana");
        Vuelta buena = new Vuelta(stateDe(url), TiktokFalso.CODIGO, scopesDe(url), null);

        assertThat(conexiones.conectar(new Vuelta("inventado", TiktokFalso.CODIGO, null, null)))
                .isEqualTo(Resultado.ENLACE_CADUCADO);
        assertThat(conexiones.conectar(new Vuelta(null, TiktokFalso.CODIGO, null, null)))
                .isEqualTo(Resultado.ENLACE_CADUCADO);
        assertThat(repositorio.count()).isZero();

        assertThat(conexiones.conectar(buena)).isEqualTo(Resultado.CONECTADA);
        assertThat(conexiones.conectar(buena)).as("un solo uso").isEqualTo(Resultado.ENLACE_CADUCADO);
        assertThat(auditadas(Acciones.TIKTOK_CONECTADA)).hasSize(1);
    }

    @Test
    @DisplayName("cancelar en TikTok: cancelada; otro error: fallo; y el state queda gastado")
    void canceladaYError() {
        String state = stateDe(conexiones.iniciar("Ana"));
        assertThat(conexiones.conectar(new Vuelta(state, null, null, "access_denied"))).isEqualTo(Resultado.CANCELADA);
        assertThat(conexiones.conectar(new Vuelta(state, TiktokFalso.CODIGO, null, null)))
                .isEqualTo(Resultado.ENLACE_CADUCADO);

        String otro = stateDe(conexiones.iniciar("Ana"));
        assertThat(conexiones.conectar(new Vuelta(otro, null, null, "server_error"))).isEqualTo(Resultado.FALLO);

        String sinCodigo = stateDe(conexiones.iniciar("Ana"));
        assertThat(conexiones.conectar(new Vuelta(sinCodigo, " ", null, null))).isEqualTo(Resultado.FALLO);
        assertThat(repositorio.count()).isZero();
    }

    @Test
    @DisplayName("faltan permisos, en la vuelta o en el canje: faltan-permisos y nada se guarda")
    void faltanPermisos() {
        String state = stateDe(conexiones.iniciar("Ana"));
        assertThat(conexiones.conectar(new Vuelta(state, TiktokFalso.CODIGO, "user.info.basic,video.list", null)))
                .isEqualTo(Resultado.FALTAN_PERMISOS);

        falso.simular(Fallo.FALTAN_PERMISOS);
        String otro = stateDe(conexiones.iniciar("Ana"));
        assertThat(conexiones.conectar(new Vuelta(otro, TiktokFalso.CODIGO, null, null)))
                .isEqualTo(Resultado.FALTAN_PERMISOS);

        assertThat(repositorio.count()).isZero();
        assertThat(auditadas(Acciones.TIKTOK_CONECTADA)).isEmpty();
    }

    @Test
    @DisplayName("el canje va una sola vez: TikTok caído es no-disponible y un código que no vale, fallo")
    void canjeUnaVez() {
        TiktokDePrueba tiktok = dePrueba();
        ConexionesTiktok servicio = con(tiktok);

        String state = stateDe(servicio.iniciar("Ana"));
        falso.simular(Fallo.CAIDO);
        Vuelta vuelta = new Vuelta(state, TiktokFalso.CODIGO, null, null);
        assertThat(servicio.conectar(vuelta)).isEqualTo(Resultado.NO_DISPONIBLE);
        assertThat(tiktok.canjes).hasValue(1);

        // Volver a abrir la misma vuelta no canjea otra vez: el state ya se gastó.
        falso.simular(Fallo.NINGUNO);
        assertThat(servicio.conectar(vuelta)).isEqualTo(Resultado.ENLACE_CADUCADO);
        assertThat(tiktok.canjes).hasValue(1);

        String otro = stateDe(servicio.iniciar("Ana"));
        assertThat(servicio.conectar(new Vuelta(otro, "CODIGO-QUE-NO-VALE", null, null))).isEqualTo(Resultado.FALLO);
        assertThat(tiktok.canjes).hasValue(2);
        assertThat(repositorio.count()).isZero();
    }

    @Test
    @DisplayName("staffUsuario vacío o de más de 120 caracteres: no se crea ningún state")
    void staffUsuario() {
        assertThatThrownBy(() -> conexiones.iniciar(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conexiones.iniciar(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conexiones.iniciar("a".repeat(121))).isInstanceOf(IllegalArgumentException.class);
        assertThat(conexiones.iniciar("a".repeat(120))).contains("state=");
    }

    // ------------------------------------------------------------------ el permiso vigente (T025)

    @Test
    @DisplayName("sin conexión: SinConexion; para reconectar: Reconectar con su motivo")
    void sinConexionYReconectar() {
        assertThatThrownBy(conexiones::permisoVigente).isInstanceOf(FalloTiktok.SinConexion.class);

        conectar(conexiones, "Ana");
        assertThat(conexiones.permisoVigente()).isEqualTo(acceso());

        jdbc.sql("update crm.redes_tiktok_conexion set estado = 'RECONECTAR', motivo = 'Se retiró en TikTok.'").update();
        assertThatThrownBy(conexiones::permisoVigente).isInstanceOf(FalloTiktok.Reconectar.class)
                .hasMessage("Se retiró en TikTok.");
    }

    @Test
    @DisplayName("renueva si quedan menos de 10 minutos y guarda SIEMPRE el permiso de renovación nuevo (TikTok lo rota)")
    void renuevaYGuardaLaRotacion() {
        conectar(conexiones, "Ana");
        String accesoAntes = acceso();
        String renovacionAntes = renovacion();
        caducaElAcceso();

        String nuevo = conexiones.permisoVigente();

        assertThat(nuevo).isNotEqualTo(accesoAntes).isEqualTo(acceso());
        assertThat(renovacion()).isNotEqualTo(renovacionAntes);
        TiktokConexion c = vigente();
        assertThat(c.getRenovadaEn()).isNotNull();
        assertThat(c.getAccesoVenceEn()).isAfter(reloj.instant().plus(Duration.ofHours(23)));

        // El falso ya no acepta la renovación de antes: si no se hubiera guardado la nueva, esto pediría reconectar.
        caducaElAcceso();
        assertThatCode(conexiones::permisoVigente).doesNotThrowAnyException();
        assertThat(vigente().getEstado()).isEqualTo(Estado.ACTIVA);
        assertThat(auditadas(Acciones.TIKTOK_RECONECTAR)).isEmpty();
    }

    @Test
    @DisplayName("con más de 10 minutos por delante no renueva")
    void noRenuevaSinHaceFalta() {
        TiktokDePrueba tiktok = dePrueba();
        ConexionesTiktok servicio = con(tiktok);
        conectar(servicio, "Ana");

        servicio.permisoVigente();
        servicio.leerPerfil();

        assertThat(tiktok.renovaciones).hasValue(0);
    }

    @Test
    @DisplayName("dos lecturas a la vez que necesitan renovar: se renueva una sola vez y las dos usan el mismo permiso")
    void unaSolaRenovacion() throws Exception {
        TiktokDePrueba tiktok = dePrueba();
        tiktok.esperaAlRenovarMs = 300;
        ConexionesTiktok servicio = con(tiktok);
        conectar(servicio, "Ana");
        caducaElAcceso();

        CountDownLatch salida = new CountDownLatch(1);
        try (ExecutorService hilos = Executors.newFixedThreadPool(2)) {
            Future<String> uno = hilos.submit(() -> {
                salida.await();
                return servicio.permisoVigente();
            });
            Future<String> dos = hilos.submit(() -> {
                salida.await();
                return servicio.permisoVigente();
            });
            salida.countDown();

            assertThat(uno.get(10, TimeUnit.SECONDS)).isEqualTo(dos.get(10, TimeUnit.SECONDS)).isEqualTo(acceso());
        }
        assertThat(tiktok.renovaciones).hasValue(1);
    }

    @Test
    @DisplayName("TikTok no acepta el permiso de acceso (access_token_invalid): renueva una vez y repite la lectura")
    void accesoInvalidoRenuevaUnaVez() {
        conectar(conexiones, "Ana");
        String antes = acceso();
        falso.simular(Fallo.ACCESO_INVALIDO);

        assertThat(conexiones.leerPerfil().usuario()).isEqualTo(TiktokFalso.USUARIO);

        assertThat(acceso()).isNotEqualTo(antes);
        assertThat(vigente().getEstado()).isEqualTo(Estado.ACTIVA);
    }

    @Test
    @DisplayName("si tras renovar sigue sin aceptarlo, o el fallo es de otro permiso: RECONECTAR, auditado con «sistema»")
    void lecturaQueNoAceptaElPermiso() {
        TiktokDePrueba tiktok = dePrueba();
        ConexionesTiktok servicio = con(tiktok);
        conectar(servicio, "Ana");

        tiktok.falloEnLecturas = new FalloTiktok.Reconectar("no", "access_token_invalid", "LOG1");
        assertThatThrownBy(servicio::leerPerfil).isInstanceOf(FalloTiktok.Reconectar.class)
                .hasMessage("TikTok ya no deja leer la cuenta con el permiso que se le dio. Hay que reconectar TikTok.");
        assertThat(tiktok.renovaciones).hasValue(1);
        assertThat(vigente().getEstado()).isEqualTo(Estado.RECONECTAR);

        // Otra conexión, otro permiso que falta: sin renovar.
        tiktok.falloEnLecturas = null;
        conectar(servicio, "Ana");
        tiktok.falloEnLecturas = new FalloTiktok.Reconectar("no", "scope_not_authorized", null);
        assertThatThrownBy(servicio::leerVideos).isInstanceOf(FalloTiktok.Reconectar.class);
        assertThat(tiktok.renovaciones).hasValue(1);
        assertThat(vigente().getEstado()).isEqualTo(Estado.RECONECTAR);

        List<Map<String, Object>> auditadas = auditadas(Acciones.TIKTOK_RECONECTAR);
        assertThat(auditadas).hasSize(2);
        assertThat(auditadas).allSatisfy(fila -> assertThat(fila).containsEntry("actor", ConexionesTiktok.SISTEMA));
        assertThat(auditadas.getLast()).containsEntry("detalle", "{\"codigoTiktok\":\"scope_not_authorized\"}");
    }

    @Test
    @DisplayName("TikTok rechaza la renovación: RECONECTAR con su motivo, una sola auditoría aunque se vuelva a leer")
    void renovacionRechazada() {
        conectar(conexiones, "Ana");
        caducaElAcceso();
        falso.simular(Fallo.RENOVACION_RECHAZADA);

        assertThatThrownBy(conexiones::permisoVigente).isInstanceOf(FalloTiktok.Reconectar.class)
                .hasMessageContaining("Hay que reconectar TikTok");
        assertThatThrownBy(conexiones::permisoVigente).isInstanceOf(FalloTiktok.Reconectar.class);

        TiktokConexion c = vigente();
        assertThat(c.getEstado()).isEqualTo(Estado.RECONECTAR);
        assertThat(c.getMotivo()).contains("ya no acepta el permiso");
        assertThat(auditadas(Acciones.TIKTOK_RECONECTAR)).singleElement()
                .satisfies(fila -> assertThat(fila).containsEntry("actor", "sistema").containsEntry("entidad_id", c.getId()));
    }

    @Test
    @DisplayName("el permiso de renovación caducó: RECONECTAR sin llamar a TikTok")
    void renovacionCaducada() {
        TiktokDePrueba tiktok = dePrueba();
        ConexionesTiktok servicio = con(tiktok);
        conectar(servicio, "Ana");
        caducaElAcceso();
        jdbc.sql("update crm.redes_tiktok_conexion set renovacion_vence_en = :vence")
                .param("vence", Timestamp.from(reloj.instant().minus(Duration.ofDays(1)))).update();

        assertThatThrownBy(servicio::permisoVigente).isInstanceOf(FalloTiktok.Reconectar.class)
                .hasMessageContaining("caducó");
        assertThat(tiktok.renovaciones).hasValue(0);
        assertThat(vigente().getEstado()).isEqualTo(Estado.RECONECTAR);
    }

    @Test
    @DisplayName("un permiso guardado que no se puede descifrar (otra clave): RECONECTAR")
    void indescifrable() {
        conectar(conexiones, "Ana");
        jdbc.sql("update crm.redes_tiktok_conexion set acceso_cifrado = 'v1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=='").update();

        assertThatThrownBy(conexiones::permisoVigente).isInstanceOf(FalloTiktok.Reconectar.class)
                .hasMessageContaining("clave de cifrado");
        assertThat(vigente().getEstado()).isEqualTo(Estado.RECONECTAR);
    }

    @Test
    @DisplayName("TikTok caído al renovar, o limitando las lecturas: el fallo sube y la conexión sigue ACTIVA")
    void fallosQueNoCambianElEstado() {
        conectar(conexiones, "Ana");
        caducaElAcceso();
        falso.simular(Fallo.CAIDO);
        assertThatThrownBy(conexiones::permisoVigente).isInstanceOf(FalloTiktok.NoDisponible.class);

        falso.simular(Fallo.LIMITE);
        assertThatThrownBy(conexiones::leerPerfil).isInstanceOf(FalloTiktok.LimiteDeLlamadas.class);

        assertThat(vigente().getEstado()).isEqualTo(Estado.ACTIVA);
        assertThat(auditadas(Acciones.TIKTOK_RECONECTAR)).isEmpty();
    }

    @Test
    @DisplayName("leerVideos: los 40 más recientes en páginas de 20, de más nuevo a más viejo")
    void cuarentaVideos() {
        conectar(conexiones, "Ana");

        var videos = conexiones.leerVideos();

        assertThat(videos).hasSize(40);
        assertThat(videos).extracting(v -> v.publicadoEn()).isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(videos).extracting(v -> v.id()).doesNotHaveDuplicates();
    }

    // ------------------------------------------------------------------ desconectar (T026)

    @Test
    @DisplayName("desconectar: retira en TikTok, borra los permisos, DESCONECTADA, auditada; las fotos se quedan")
    void desconectar() {
        conectar(conexiones, "Ana");
        TiktokConexion c = vigente();
        String accesoAntes = acceso();
        LocalDate hoy = LocalDate.now(reloj.withZone(LIMA));
        fotos.save(new TiktokFotoCuenta(c.getOpenId(), hoy, 10L, 1L, 2L, 3L, "renaser_demo", "Renaser Demo",
                reloj.instant()));

        conexiones.desconectar("Luis");

        assertThat(repositorio.findByVigenteTrue()).isEmpty();
        TiktokConexion d = repositorio.findById(c.getId()).orElseThrow();
        assertThat(d.getEstado()).isEqualTo(Estado.DESCONECTADA);
        assertThat(d.getAccesoCifrado()).isNull();
        assertThat(d.getRenovacionCifrada()).isNull();
        assertThat(d.getDesconectadaPor()).isEqualTo("consola:Luis");
        assertThatThrownBy(() -> falso.perfil(accesoAntes)).as("TikTok ya no acepta el permiso")
                .isInstanceOf(FalloTiktok.Reconectar.class);
        assertThat(fotos.findByOpenIdAndDia(c.getOpenId(), hoy)).isPresent();
        assertThat(auditadas(Acciones.TIKTOK_DESCONECTADA)).singleElement()
                .satisfies(fila -> assertThat(fila).containsEntry("actor", "consola:Luis"));
    }

    @Test
    @DisplayName("aunque TikTok falle al retirar, se desconecta; e idempotente: sin conexión no hace nada")
    void desconectarAunqueFalle() {
        conexiones.desconectar("Ana");
        assertThat(auditadas(Acciones.TIKTOK_DESCONECTADA)).isEmpty();

        conectar(conexiones, "Ana");
        falso.simular(Fallo.CAIDO);
        conexiones.desconectar("Ana");
        conexiones.desconectar("Ana");

        assertThat(repositorio.findByVigenteTrue()).isEmpty();
        assertThat(auditadas(Acciones.TIKTOK_DESCONECTADA)).hasSize(1);
        assertThatThrownBy(() -> conexiones.desconectar(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
