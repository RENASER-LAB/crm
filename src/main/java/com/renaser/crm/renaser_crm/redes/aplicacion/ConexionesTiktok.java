package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.renaser.crm.renaser_crm.redes.TiktokProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVuelta.EstadoVuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion.Estado;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion.PermisosCifrados;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * La conexión con la cuenta de TikTok del centro (specs/007, T024–T026; data-model §1, research R2, R3 y
 * R14): conectar desde la vuelta, tener siempre un permiso de acceso que valga, desconectar y decir en qué
 * estado está.
 *
 * <p><b>Los permisos de la cuenta</b> solo existen en claro dentro de este servicio y mientras dura una
 * llamada: se guardan cifrados ({@link CifradoDeTokens}) y ningún registro, excepción ni respuesta los lleva.
 * Tampoco el código de autorización ni el {@code open_id}.
 *
 * <p><b>Renovar</b> (R3): antes de leer, si al permiso de acceso le quedan menos de {@link #MARGEN_RENOVAR
 * 10 minutos}; y una vez, si TikTok dice {@code access_token_invalid}. Siempre se guarda el permiso de
 * renovación que llega, porque TikTok puede rotarlo. Un candado hace que dos lecturas a la vez renueven una
 * sola vez: la segunda espera y usa el permiso nuevo. Si TikTok rechaza la renovación, el de renovación caducó
 * o no se puede descifrar, la conexión pasa a {@code RECONECTAR} y se audita {@code TIKTOK_RECONECTAR} con el
 * actor {@code sistema}. Un fallo de red, un 5xx o el límite de llamadas no cambian el estado.
 *
 * <p>Ninguna llamada a TikTok va dentro de una transacción de la base: primero se habla con TikTok y después
 * se guarda, con su auditoría, en una transacción corta.
 */
@Service
public class ConexionesTiktok {

    private static final Logger log = LoggerFactory.getLogger(ConexionesTiktok.class);

    /** La entidad de la auditoría (research R14). */
    public static final String ENTIDAD = "TIKTOK_CONEXION";
    /** El actor de lo que hace el CRM solo. */
    public static final String SISTEMA = "sistema";
    static final String CONSOLA = "consola:";
    /** Se renueva si al permiso de acceso le queda menos que esto (R3). */
    static final Duration MARGEN_RENOVAR = Duration.ofMinutes(10);
    /** El estado avisa si al de renovación le queda menos que esto (R3). */
    static final Duration AVISO_RENOVACION = Duration.ofDays(30);
    /** Como en el contrato: {@code staffUsuario} de 1 a 120 caracteres. */
    static final int STAFF_MAXIMO = 120;
    /** El {@code error} de la vuelta cuando la persona no acepta en TikTok [F1]. */
    static final String CANCELADA_EN_TIKTOK = "access_denied";
    static final String ACCESO_INVALIDO = "access_token_invalid";
    /** Un {@code error} de la vuelta que se puede registrar: lo demás sale como {@code (otro)}. */
    private static final Pattern ERROR_REGISTRABLE = Pattern.compile("[a-z0-9_.]{1,64}");

    static final String MOTIVO_RECHAZADA =
            "TikTok ya no acepta el permiso de la cuenta (se retiró o caducó). Hay que reconectar TikTok.";
    static final String MOTIVO_CADUCADA = "El permiso de TikTok caducó (dura un año). Hay que reconectar TikTok.";
    static final String MOTIVO_INDESCIFRABLE =
            "No se pudo leer el permiso guardado de TikTok (cambió la clave de cifrado). Hay que reconectar TikTok.";
    static final String MOTIVO_SIN_PERMISO =
            "TikTok ya no deja leer la cuenta con el permiso que se le dio. Hay que reconectar TikTok.";

    /** El resultado de la vuelta: va tal cual en {@code /redes?red=tiktok&tiktok=<valor>} (contrato). */
    public enum Resultado {
        CONECTADA("conectada"),
        CANCELADA("cancelada"),
        FALTAN_PERMISOS("faltan-permisos"),
        ENLACE_CADUCADO("enlace-caducado"),
        NO_DISPONIBLE("no-disponible"),
        FALLO("fallo");

        private final String valor;

        Resultado(String valor) {
            this.valor = valor;
        }

        public String valor() {
            return valor;
        }
    }

    /**
     * Lo que trae la vuelta de TikTok [F1]. {@link #toString()} no enseña ni el código ni el {@code state}.
     *
     * @param permisos {@code scopes}: los concedidos, separados por comas
     * @param error    {@code error}, si la persona canceló o TikTok no pudo autorizar
     */
    public record Vuelta(String state, String codigo, String permisos, String error) {

        @Override
        public String toString() {
            return "Vuelta[state=" + (vacio(state) ? "(no)" : "***") + ", codigo=" + (vacio(codigo) ? "(no)" : "***")
                    + ", permisos=" + permisos + ", error=" + registrable(error) + "]";
        }
    }

    private final AutorizacionTiktok autorizacion;
    private final LectorTiktok lector;
    private final TiktokConexionRepository conexiones;
    private final TiktokFotoCuentaRepository fotos;
    private final CifradoDeTokens cifrado;
    private final EstadosDeVuelta estados;
    private final AuditoriaService auditoria;
    private final TiktokProperties propiedades;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final ReentrantLock candado = new ReentrantLock();

    public ConexionesTiktok(AutorizacionTiktok autorizacion, LectorTiktok lector, TiktokConexionRepository conexiones,
                            TiktokFotoCuentaRepository fotos, CifradoDeTokens cifrado, EstadosDeVuelta estados,
                            AuditoriaService auditoria, TiktokProperties propiedades,
                            PlatformTransactionManager transacciones, Clock reloj) {
        this.autorizacion = autorizacion;
        this.lector = lector;
        this.conexiones = conexiones;
        this.fotos = fotos;
        this.cifrado = cifrado;
        this.estados = estados;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.transaccion = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ conectar (T024)

    /**
     * Empieza a conectar: crea el {@code state} de un solo uso y devuelve la URL de TikTok a la que la consola
     * manda al navegador (en el falso, la propia dirección de vuelta).
     *
     * @throws IllegalArgumentException si falta {@code staffUsuario} o pasa de 120 caracteres (400)
     * @throws FalloTiktok.SinApp       sin la app configurada (503)
     */
    public String iniciar(String staffUsuario) {
        String quien = staff(staffUsuario);
        if (!autorizacion.disponible()) throw new FalloTiktok.SinApp();
        String state = estados.crear(quien);
        try {
            return autorizacion.urlAutorizacion(state);
        } catch (RuntimeException e) {
            estados.consumir(state);
            throw e;
        }
    }

    /**
     * La vuelta desde TikTok: consume el {@code state}, canjea el código <b>una sola vez</b> (sin reintento: es
     * de un solo uso), exige los cuatro permisos, cifra y guarda, y audita {@code TIKTOK_CONECTADA} con
     * {@code consola:<staffUsuario>}.
     * <ul>
     *   <li>la misma cuenta que la vigente: la misma fila, otra vez {@code ACTIVA};</li>
     *   <li>otra cuenta: la anterior pasa a {@code DESCONECTADA} (sin retirar nada en TikTok: es otra cuenta y
     *       su permiso caducará) y se crea una nueva.</li>
     * </ul>
     * Nunca lanza por algo que venga de TikTok o de la URL: todo es un {@link Resultado}.
     */
    public Resultado conectar(Vuelta vuelta) {
        Optional<EstadoVuelta> estado = estados.consumir(vuelta.state());
        if (estado.isEmpty()) return registrar(Resultado.ENLACE_CADUCADO, null);
        if (!vacio(vuelta.error())) {
            return registrar(CANCELADA_EN_TIKTOK.equals(vuelta.error()) ? Resultado.CANCELADA : Resultado.FALLO,
                    "error=" + registrable(vuelta.error()));
        }
        if (vacio(vuelta.codigo())) return registrar(Resultado.FALLO, "sin código");
        if (vuelta.permisos() != null) {
            List<String> faltan = faltan(separar(vuelta.permisos()));
            if (!faltan.isEmpty()) return registrar(Resultado.FALTAN_PERMISOS, "faltan " + faltan);
        }

        TokensTiktok tokens;
        try {
            tokens = autorizacion.canjear(vuelta.codigo());
        } catch (FalloTiktok e) {
            Resultado resultado = switch (e) {
                case FalloTiktok.SinApp _, FalloTiktok.NoDisponible _, FalloTiktok.LimiteDeLlamadas _ ->
                        Resultado.NO_DISPONIBLE;
                case FalloTiktok.Reconectar _, FalloTiktok.SinConexion _ -> Resultado.FALLO;
            };
            return registrar(resultado, "canje " + tecnico(e));
        }
        List<String> faltan = tokens.faltan(AutorizacionTiktok.PERMISOS);
        if (!faltan.isEmpty()) return registrar(Resultado.FALTAN_PERMISOS, "el canje no trae " + faltan);
        if (vacio(tokens.openId()) || vacio(tokens.acceso()) || vacio(tokens.renovacion())) {
            return registrar(Resultado.FALLO, "el canje no trae la cuenta o los permisos");
        }

        PerfilTiktok perfil = perfilAlConectar(tokens.acceso());
        TiktokConexion conexion = guardarConexion(tokens, perfil, CONSOLA + estado.get().staffUsuario());
        log.info("redes.tiktok.vuelta resultado=conectada conexion={} por={}", conexion.getId(),
                conexion.getConectadaPor());
        return Resultado.CONECTADA;
    }

    /** El nombre de la cuenta para «Conectada como @…»; si TikTok no lo da ahora, lo pone la foto diaria. */
    private PerfilTiktok perfilAlConectar(String acceso) {
        try {
            return lector.perfil(acceso);
        } catch (FalloTiktok e) {
            log.warn("redes.tiktok: conectada, pero sin leer el perfil todavía ({})", tecnico(e));
            return null;
        }
    }

    private TiktokConexion guardarConexion(TokensTiktok tokens, PerfilTiktok perfil, String actor) {
        PermisosCifrados cifrados = new PermisosCifrados(cifrado.cifrar(tokens.acceso(), tokens.openId()),
                tokens.accesoVenceEn(), cifrado.cifrar(tokens.renovacion(), tokens.openId()),
                tokens.renovacionVenceEn());
        String permisos = String.join(",", tokens.permisos());
        candado.lock();
        try {
            return transaccion.execute(_ -> {
                Instant ahora = reloj.instant();
                TiktokConexion conexion = conexiones.findByVigenteTrue().orElse(null);
                if (conexion != null && !conexion.getOpenId().equals(tokens.openId())) {
                    conexion.desconectar(actor, ahora);
                    // Antes de insertar la nueva: «vigente» es UNIQUE y Hibernate insertaría antes de actualizar.
                    conexiones.saveAndFlush(conexion);
                    auditoria.registrar(actor, Acciones.TIKTOK_DESCONECTADA, ENTIDAD, conexion.getId(),
                            "Se conectó otra cuenta de TikTok", detalle(conexion.getUsuario()));
                    conexion = null;
                }
                if (conexion == null) {
                    conexion = new TiktokConexion(Uuid7.nuevo(reloj), tokens.openId(), permisos, cifrados, actor, ahora);
                } else {
                    conexion.reconectar(permisos, cifrados, actor, ahora);
                }
                if (perfil != null) conexion.ponerCuenta(perfil.usuario(), perfil.nombre());
                conexiones.save(conexion);
                auditoria.registrar(actor, Acciones.TIKTOK_CONECTADA, ENTIDAD, conexion.getId(), null,
                        detalle(conexion.getUsuario()));
                return conexion;
            });
        } finally {
            candado.unlock();
        }
    }

    // ------------------------------------------------------------------ el permiso vigente (T025)

    /**
     * La conexión {@code ACTIVA}, sin llamar a TikTok.
     *
     * @throws FalloTiktok.SinApp       sin la app (503)
     * @throws FalloTiktok.SinConexion  sin ninguna conexión vigente (409)
     * @throws FalloTiktok.Reconectar   si hay que reconectar, con su motivo (409)
     */
    public TiktokConexion activa() {
        if (!autorizacion.disponible()) throw new FalloTiktok.SinApp();
        TiktokConexion conexion = conexiones.findByVigenteTrue().orElseThrow(FalloTiktok.SinConexion::new);
        if (conexion.getEstado() != Estado.ACTIVA) {
            throw new FalloTiktok.Reconectar(conexion.getMotivo() == null ? MOTIVO_RECHAZADA : conexion.getMotivo());
        }
        return conexion;
    }

    /**
     * Un permiso de acceso que vale, en claro y solo para la llamada que viene: renueva antes si le quedan
     * menos de 10 minutos.
     */
    public String permisoVigente() {
        TiktokConexion conexion = activa();
        if (caducaPronto(conexion)) return renovarSiHaceFalta(null);
        return descifrarOReconectar(conexion, conexion.getAccesoCifrado());
    }

    /**
     * Hace una lectura con el permiso vigente. Si TikTok dice que ese permiso ya no vale
     * ({@code access_token_invalid}), renueva una vez y repite; si vuelve a fallar, o el fallo es de otro
     * permiso (p. ej. {@code scope_not_authorized}), la conexión pasa a {@code RECONECTAR}.
     */
    public <T> T conPermiso(Function<String, T> lectura) {
        String acceso = permisoVigente();
        try {
            return lectura.apply(acceso);
        } catch (FalloTiktok.Reconectar e) {
            if (e.codigoTiktok() != null && !ACCESO_INVALIDO.equals(e.codigoTiktok())) {
                throw pasarAReconectar(MOTIVO_SIN_PERMISO, e);
            }
            log.info("redes.tiktok: TikTok no aceptó el permiso de acceso; se renueva una vez ({})", tecnico(e));
            String nuevo = renovarSiHaceFalta(acceso);
            try {
                return lectura.apply(nuevo);
            } catch (FalloTiktok.Reconectar otra) {
                throw pasarAReconectar(MOTIVO_SIN_PERMISO, otra);
            }
        }
    }

    /** El perfil de la cuenta conectada, con sus cifras de ahora. */
    public PerfilTiktok leerPerfil() {
        return conPermiso(lector::perfil);
    }

    /**
     * Los {@code videos-maximos} (40) vídeos públicos más recientes, en páginas de 20 (research R9), de más
     * nuevo a más viejo.
     */
    public List<VideoTiktok> leerVideos() {
        int maximo = propiedades.videosMaximos();
        return conPermiso(acceso -> {
            List<VideoTiktok> videos = new ArrayList<>(maximo);
            Long cursor = null;
            while (videos.size() < maximo) {
                PaginaVideos pagina = lector.videos(acceso, cursor, Math.min(20, maximo - videos.size()));
                videos.addAll(pagina.videos());
                if (!pagina.hayMas() || pagina.cursor() == null || pagina.videos().isEmpty()) break;
                cursor = pagina.cursor();
            }
            return videos.size() > maximo ? List.copyOf(videos.subList(0, maximo)) : List.copyOf(videos);
        });
    }

    /**
     * Bajo el candado, con la conexión releída: si otro hilo ya renovó (o {@code rechazado} ya no es el
     * guardado), usa el suyo; si no, renueva.
     *
     * @param rechazado el permiso de acceso que TikTok acaba de rechazar; nulo si solo caduca pronto
     */
    private String renovarSiHaceFalta(String rechazado) {
        candado.lock();
        try {
            TiktokConexion conexion = activa();
            String acceso = descifrarOReconectar(conexion, conexion.getAccesoCifrado());
            boolean yaRenovado = rechazado != null ? !rechazado.equals(acceso) : !caducaPronto(conexion);
            return yaRenovado ? acceso : renovar(conexion);
        } finally {
            candado.unlock();
        }
    }

    private String renovar(TiktokConexion conexion) {
        Instant ahora = reloj.instant();
        if (conexion.getRenovacionVenceEn() != null && !ahora.isBefore(conexion.getRenovacionVenceEn())) {
            throw pasarAReconectar(MOTIVO_CADUCADA, null);
        }
        String renovacion = descifrarOReconectar(conexion, conexion.getRenovacionCifrada());
        TokensTiktok tokens;
        try {
            tokens = autorizacion.renovar(renovacion);
        } catch (FalloTiktok.Reconectar e) {
            throw pasarAReconectar(MOTIVO_RECHAZADA, e);
        }
        // Un fallo de red, un 5xx o el límite de llamadas suben sin cambiar el estado: se enseña la copia.

        String openId = conexion.getOpenId();
        boolean rota = !vacio(tokens.renovacion());
        PermisosCifrados cifrados = new PermisosCifrados(cifrado.cifrar(tokens.acceso(), openId),
                tokens.accesoVenceEn(),
                rota ? cifrado.cifrar(tokens.renovacion(), openId) : conexion.getRenovacionCifrada(),
                rota ? tokens.renovacionVenceEn() : conexion.getRenovacionVenceEn());
        transaccion.executeWithoutResult(_ -> {
            TiktokConexion fresca = conexiones.findById(conexion.getId()).orElseThrow(FalloTiktok.SinConexion::new);
            if (fresca.getEstado() != Estado.ACTIVA) throw new FalloTiktok.SinConexion();
            fresca.renovar(cifrados, ahora);
            conexiones.save(fresca);
        });
        log.info("redes.tiktok.renovada conexion={} rota={}", conexion.getId(), rota);
        return tokens.acceso();
    }

    private String descifrarOReconectar(TiktokConexion conexion, String cifradoGuardado) {
        try {
            return cifrado.descifrar(cifradoGuardado, conexion.getOpenId());
        } catch (CifradoDeTokens.Indescifrable e) {
            throw pasarAReconectar(MOTIVO_INDESCIFRABLE, null);
        }
    }

    /**
     * La conexión vigente pasa a {@code RECONECTAR} con su motivo, y se audita {@code TIKTOK_RECONECTAR} con el
     * actor {@code sistema} (solo la primera vez). Devuelve el fallo que hay que lanzar.
     */
    private FalloTiktok.Reconectar pasarAReconectar(String motivo, FalloTiktok causa) {
        String codigo = causa == null ? null : causa.codigoTiktok();
        String logId = causa == null ? null : causa.logId();
        transaccion.executeWithoutResult(_ -> conexiones.findByVigenteTrue()
                .filter(c -> c.getEstado() == Estado.ACTIVA)
                .ifPresent(c -> {
                    c.pedirReconectar(motivo);
                    conexiones.save(c);
                    auditoria.registrar(SISTEMA, Acciones.TIKTOK_RECONECTAR, ENTIDAD, c.getId(), motivo,
                            codigo == null ? null : "{\"codigoTiktok\":\"" + registrable(codigo) + "\"}");
                    log.warn("redes.tiktok.reconectar conexion={} ({})", c.getId(), causa == null ? motivo : tecnico(causa));
                }));
        return new FalloTiktok.Reconectar(motivo, codigo, logId);
    }

    private boolean caducaPronto(TiktokConexion conexion) {
        Instant vence = conexion.getAccesoVenceEn();
        return vence == null || !reloj.instant().plus(MARGEN_RENOVAR).isBefore(vence);
    }

    // ------------------------------------------------------------------ desconectar (T026)

    /**
     * Desconecta: retira el permiso en TikTok y, aunque TikTok falle, borra los permisos guardados, deja la
     * conexión {@code DESCONECTADA} y audita {@code TIKTOK_DESCONECTADA}. Idempotente: sin conexión no hace
     * nada. Las fotos diarias se conservan (decisión del dueño).
     *
     * @throws IllegalArgumentException si falta {@code staffUsuario} o pasa de 120 caracteres (400)
     */
    public void desconectar(String staffUsuario) {
        String actor = CONSOLA + staff(staffUsuario);
        Optional<TiktokConexion> vigente = conexiones.findByVigenteTrue();
        if (vigente.isEmpty()) return;
        TiktokConexion conexion = vigente.get();
        try {
            autorizacion.retirar(cifrado.descifrar(conexion.getAccesoCifrado(), conexion.getOpenId()));
        } catch (FalloTiktok e) {
            log.warn("redes.tiktok: no se pudo retirar el permiso en TikTok; se borra igual ({})", tecnico(e));
        } catch (CifradoDeTokens.Indescifrable e) {
            log.warn("redes.tiktok: el permiso guardado no se pudo descifrar para retirarlo; se borra igual");
        }
        candado.lock();
        try {
            transaccion.executeWithoutResult(_ -> conexiones.findById(conexion.getId())
                    .filter(c -> c.getEstado() != Estado.DESCONECTADA)
                    .ifPresent(c -> {
                        c.desconectar(actor, reloj.instant());
                        conexiones.save(c);
                        auditoria.registrar(actor, Acciones.TIKTOK_DESCONECTADA, ENTIDAD, c.getId(), null,
                                detalle(c.getUsuario()));
                    }));
        } finally {
            candado.unlock();
        }
        log.info("redes.tiktok.desconectada conexion={} por={}", conexion.getId(), actor);
    }

    // ------------------------------------------------------------------ el estado (T027)

    /** {@code GET …/estado}: no llama a TikTok. */
    public RespuestasTiktok.Estado estado() {
        String app = autorizacion.disponible() ? "LISTA" : "FALTA";
        Optional<TiktokConexion> vigente = conexiones.findByVigenteTrue();
        if (vigente.isEmpty()) {
            return new RespuestasTiktok.Estado(propiedades.modo(), app, "SIN_CONECTAR", null, null, null, null, null,
                    null, null, null);
        }
        TiktokConexion c = vigente.get();
        Optional<TiktokFotoCuenta> ultima = fotos.findFirstByOpenIdOrderByDiaDesc(c.getOpenId());
        String usuario = c.getUsuario() != null ? c.getUsuario() : ultima.map(TiktokFotoCuenta::getUsuario).orElse(null);
        String nombre = c.getNombre() != null ? c.getNombre() : ultima.map(TiktokFotoCuenta::getNombre).orElse(null);
        RespuestasTiktok.Cuenta cuenta = usuario == null ? null
                : new RespuestasTiktok.Cuenta(usuario, nombre, null, ultima.map(TiktokFotoCuenta::getSeguidores).orElse(null));
        List<String> permisos = separar(c.getPermisos());
        Instant venceRenovacion = c.getRenovacionVenceEn();
        boolean avisar = venceRenovacion != null && reloj.instant().plus(AVISO_RENOVACION).isAfter(venceRenovacion);
        String conectadaPor = c.getConectadaPor() != null && c.getConectadaPor().startsWith(CONSOLA)
                ? c.getConectadaPor().substring(CONSOLA.length()) : c.getConectadaPor();
        return new RespuestasTiktok.Estado(propiedades.modo(), app, c.getEstado().name(),
                c.getEstado() == Estado.RECONECTAR ? c.getMotivo() : null, cuenta, conectadaPor, c.getConectadaEn(),
                permisos, faltan(permisos), avisar ? venceRenovacion : null,
                ultima.map(TiktokFotoCuenta::getDia).orElse(null));
    }

    // ------------------------------------------------------------------ ayudas

    /** {@code staffUsuario}, sin espacios alrededor, de 1 a 120 caracteres. */
    static String staff(String staffUsuario) {
        if (staffUsuario == null || staffUsuario.isBlank()) {
            throw new IllegalArgumentException("Falta quién conecta o desconecta TikTok (staffUsuario).");
        }
        String limpio = staffUsuario.strip();
        if (limpio.length() > STAFF_MAXIMO) {
            throw new IllegalArgumentException("staffUsuario no puede pasar de " + STAFF_MAXIMO + " caracteres.");
        }
        return limpio;
    }

    private static List<String> separar(String permisos) {
        if (permisos == null) return List.of();
        return Arrays.stream(permisos.split("[,\\s]+")).map(String::strip).filter(p -> !p.isEmpty()).toList();
    }

    private static List<String> faltan(List<String> concedidos) {
        return AutorizacionTiktok.PERMISOS.stream().filter(p -> !concedidos.contains(p)).toList();
    }

    private static Resultado registrar(Resultado resultado, String porQue) {
        if (porQue == null) {
            log.info("redes.tiktok.vuelta resultado={}", resultado.valor());
        } else {
            log.info("redes.tiktok.vuelta resultado={} ({})", resultado.valor(), porQue);
        }
        return resultado;
    }

    /** Lo técnico de un fallo, para el registro: el código del CRM, el de TikTok y el {@code log_id}. */
    private static String tecnico(FalloTiktok e) {
        return e.codigo() + (e.codigoTiktok() == null ? "" : ", TikTok: " + e.codigoTiktok())
                + (e.logId() == null ? "" : ", log_id " + e.logId());
    }

    /** Un {@code error} de la URL de vuelta: lo escribe quien hace la petición, así que se filtra por su forma. */
    static String registrable(String error) {
        if (error == null) return "(no)";
        String limpio = error.strip().toLowerCase(Locale.ROOT);
        return ERROR_REGISTRABLE.matcher(limpio).matches() ? limpio : "(otro)";
    }

    /** {@code {"usuario":"…"}} para la auditoría, sin el {@code open_id}. */
    private static String detalle(String usuario) {
        if (usuario == null) return null;
        StringBuilder json = new StringBuilder("{\"usuario\":\"");
        for (char c : usuario.toCharArray()) {
            if (c == '"' || c == '\\') json.append('\\').append(c);
            else if (c >= ' ') json.append(c);
        }
        return json.append("\"}").toString();
    }

    private static boolean vacio(String valor) {
        return valor == null || valor.isBlank();
    }
}
