package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.automatizacion.AutomatizacionProperties;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ConexionMeta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ConexionMeta.CuentaDelToken;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.databind.ObjectMapper;

/**
 * Conectar, pausar, reanudar y desconectar las cuentas de red (specs/014, «Facebook Login»). Instagram y Facebook se
 * conectan igual: se pega el token de System User, el CRM lista las cuentas que ve ({@code /me/accounts}), la persona
 * elige una y el CRM guarda cifrado (AES-GCM) el token de su <b>Página</b> y suscribe la app a la Página. Sin OAuth
 * y sin renovación: ese token no vence ({@link SaludDeTokens} solo verifica).
 *
 * <p>La credencial nunca sale en claro: ni a la consola, ni a un registro, ni a la auditoría. Hacia el portero
 * viaja re-cifrada con la clave de tránsito ({@code CatalogoParaPortero}).
 *
 * <p>Sin «modo prueba» (decisión del dueño): la seguridad es el interruptor por cuenta (nace apagada, {@code activa=false};
 * {@link #reanudar} la enciende y {@link #pausar} la apaga) y que cada cuenta arranque al {@code limiteInicialPct} % del tope de Meta.
 */
@Service
public class ConexionCuentas {

    private static final Logger log = LoggerFactory.getLogger(ConexionCuentas.class);

    static final String ACTOR = "consola";
    static final String ENTIDAD = "RED_CUENTA";
    public static final Set<String> REDES_CONECTABLES = Set.of("INSTAGRAM", "FACEBOOK");
    /** Los topes de Meta y del sistema por hora, antes de aplicar el porcentaje de arranque. */
    static final int TOPE_PRIVADA = 750;
    static final int TOPE_DM = 3750;
    static final int TOPE_PUBLICA = 375;

    /** Lo que ve la consola de una cuenta: nada de credencial. */
    public record Vista(UUID id, String red, String idExterno, String usuario, String estado, String motivoEstado,
                        Instant venceEn, boolean webhookSuscrito, Instant saludVerificadaEn, Map<String, Object> limites,
                        boolean activa, boolean sondeo, long revision, GestionPropositos.Vista proposito) {
    }

    private final RepositorioRedes repositorio;
    private final Revisiones revisiones;
    private final CifradoRedes cifrado;
    private final ConexionMeta meta;
    private final AuditoriaService auditoria;
    private final AutomatizacionProperties propiedades;
    private final RedesProperties redes;
    private final ObjectMapper json;
    private final Clock reloj;
    private final GestionPropositos propositos;

    public ConexionCuentas(RepositorioRedes repositorio, Revisiones revisiones, CifradoRedes cifrado, ConexionMeta meta,
                           AuditoriaService auditoria, AutomatizacionProperties propiedades,
                           RedesProperties redes, ObjectMapper json, Clock reloj, GestionPropositos propositos) {
        this.propositos = propositos;
        this.repositorio = repositorio;
        this.revisiones = revisiones;
        this.cifrado = cifrado;
        this.meta = meta;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.redes = redes;
        this.json = json;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ lectura

    public List<Vista> cuentas() {
        return repositorio.cuentas(false).stream().map(this::vista).toList();
    }

    public Vista cuenta(UUID id) {
        return vista(buscar(id));
    }

    Cuenta buscar(UUID id) {
        return repositorio.cuenta(id).filter(c -> !c.tombstone())
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta ya no existe."));
    }

    public Vista vista(Cuenta c) {
        return new Vista(c.id(), c.red(), c.idExterno(), c.usuario(), c.estado(), motivo(c), c.venceEn(),
                c.webhookSuscrito(), c.saludVerificadaEn(), limites(c.limites()), c.activa(), c.sondeo(), c.revision(),
                propositos.de(c.id()));
    }

    private static String motivo(Cuenta c) {
        if (!"REQUIERE_RECONEXION".equals(c.estado())) return null;
        return c.ultimoError() != null ? c.ultimoError() : "Hay que reconectar la cuenta.";
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> limites(String texto) {
        try {
            return json.readValue(texto == null || texto.isBlank() ? "{}" : texto, Map.class);
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    public record Limites(Integer privadaH, Integer dmH, Integer publicaH) {
    }

    /**
     * Cambia los límites por hora de una cuenta. Nunca por encima del techo de Meta (750 respuestas privadas, 3 750
     * mensajes y 375 respuestas públicas por hora); un campo vacío deja el valor que tenía. Sube la revisión del
     * catálogo: el portero los aplica en ≤ 60 s.
     */
    public Vista cambiarLimites(UUID id, Limites pedidos) {
        Map<String, Object> nuevos = new LinkedHashMap<>(limites(buscar(id).limites()));
        poner(nuevos, "privada_h", "respuestas privadas", pedidos.privadaH(), TOPE_PRIVADA);
        poner(nuevos, "dm_h", "mensajes directos", pedidos.dmH(), TOPE_DM);
        poner(nuevos, "publica_h", "respuestas públicas", pedidos.publicaH(), TOPE_PUBLICA);
        String texto = json.writeValueAsString(nuevos);
        return revisiones.cambio(revision -> {
            Cuenta c = buscar(id);
            Cuenta n = new Cuenta(c.id(), c.red(), c.idExterno(), c.usuario(), c.estado(), c.credencialCifrada(), c.kid(),
                    c.venceEn(), c.webhookSuscrito(), texto, c.activa(), c.sondeo(), revision, c.saludVerificadaEn(),
                    c.ultimoError(), false, c.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS), c.idPagina());
            repositorio.actualizar(n);
            auditar(Acciones.RED_CUENTA_LIMITES, n, null);
            return vista(n);
        });
    }

    private static void poner(Map<String, Object> destino, String clave, String nombre, Integer valor, int techo) {
        if (valor == null) return;
        if (valor < 0 || valor > techo) {
            throw new ErroresRedes.Invalido(clave, "Las " + nombre + " por hora van de 0 a " + techo + " (el máximo de Meta).");
        }
        destino.put(clave, valor);
    }

    String limitesIniciales() {
        int pct = propiedades.limiteInicialPct();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("privada_h", TOPE_PRIVADA * pct / 100);
        m.put("dm_h", TOPE_DM * pct / 100);
        m.put("publica_h", TOPE_PUBLICA * pct / 100);
        return json.writeValueAsString(m);
    }

    // ------------------------------------------------------------------ conectar

    /** Una cuenta para elegir: nunca el token de la Página. */
    public record Opcion(String idExterno, String usuario, String pagina, boolean conectada) {
    }

    /**
     * Lo que ve la consola en el paso de elegir. {@code tokenDelServidor} dice si hay un token configurado en el
     * servidor ({@code RENASER_REDES_META_TOKEN}); {@code usaTokenDelServidor}, si esta lista salió de él. Si hay
     * {@code aviso}, la lista viene vacía y el aviso dice en llano qué hacer (normalmente: pegar otro token).
     */
    public record Opciones(boolean tokenDelServidor, boolean usaTokenDelServidor, String aviso, List<Opcion> cuentas) {
    }

    /** Permiso sin el cual no se puede contestar mensajes, por red. */
    private static final Map<String, String> PERMISO_MENSAJERIA = Map.of("INSTAGRAM", "instagram_manage_messages",
            "FACEBOOK", "pages_messaging");

    /**
     * Paso 1. Sin token pegado, usa el del servidor (el CRM lo lee de su configuración y nunca lo manda a la consola);
     * con uno pegado, ese. Lista las cuentas de esa red que el token ve ({@code /me/accounts}). Ninguno de los dos
     * tokens se guarda: el de cada Página se pide de nuevo al conectar. Todo lo que impide listar (sin token, token
     * que Meta rechaza, sin permisos de mensajería, sin cuentas) vuelve como {@code aviso} en llano, no como error:
     * la consola lo muestra y ofrece pegar otro token.
     */
    public Opciones opciones(String red, String tokenPegado) {
        String r = redConectable(red);
        boolean hayServidor = redes.meta().tieneClave();
        boolean pegado = tokenPegado != null && !tokenPegado.isBlank();
        if (!pegado && !hayServidor) {
            return avisar(false, false, "El servidor no tiene un token de Meta configurado. Pega el token de System User.");
        }
        String token = tokenDe(tokenPegado);
        String de = pegado ? "Ese token" : "El token que tiene el servidor";
        try {
            List<CuentaDelToken> vistas = vistas(r, token);
            String falta = faltaPermiso(r, token);
            if (falta != null) {
                return avisar(hayServidor, !pegado, de + " no tiene permiso para contestar mensajes (falta " + falta
                        + "). Pega el token de System User con permisos de mensajería.");
            }
            if (vistas.isEmpty()) {
                return avisar(hayServidor, !pegado, de + " no ve ninguna cuenta de " + ("INSTAGRAM".equals(r)
                        ? "Instagram vinculada a una Página" : "Facebook") + ". Revisa a qué activos está asignado.");
            }
            return new Opciones(hayServidor, !pegado, null, vistas.stream().map(v -> new Opcion(v.idExterno(), v.usuario(),
                    v.paginaNombre(), repositorio.cuenta(r, v.idExterno())
                            .filter(c -> !c.tombstone() && !"REQUIERE_RECONEXION".equals(c.estado())).isPresent())).toList());
        } catch (ErroresRedes.NoDisponible e) {
            return avisar(hayServidor, !pegado, de + " no sirve: " + e.getMessage() + " Pega el token de System User.");
        } catch (ErroresRedes.Invalido e) {
            return avisar(hayServidor, !pegado, e.campos().values().iterator().next());
        }
    }

    private static Opciones avisar(boolean hayServidor, boolean usaServidor, String aviso) {
        return new Opciones(hayServidor, usaServidor, aviso, List.of());
    }

    /** Null si no se sabe o si está el permiso de mensajería. */
    private String faltaPermiso(String red, String token) {
        try {
            return meta.permisos(token).filter(p -> !p.contains(PERMISO_MENSAJERIA.get(red)))
                    .map(p -> PERMISO_MENSAJERIA.get(red)).orElse(null);
        } catch (ConexionMeta.FalloMeta e) {
            return null;
        }
    }

    private String tokenDe(String pegado) {
        return pegado != null && !pegado.isBlank() ? pegado.strip() : redes.meta().token();
    }

    /**
     * Paso 2: conecta la cuenta elegida con el mismo token del paso 1 (el pegado, o el del servidor si no se pegó
     * ninguno). Guarda cifrado el token de la <b>Página</b> (el de System User no se guarda) junto con el id de la
     * Página, y suscribe la app a esa Página. {@code claveSolicitud} (UUIDv7 del navegador) es el id de la cuenta:
     * repetir con lo mismo devuelve la misma; con otra cuenta, 409.
     */
    public Vista conectar(String claveSolicitud, String red, String idExterno, String tokenPegado) {
        UUID id = idDe(claveSolicitud);
        String r = redConectable(red);
        if (idExterno == null || idExterno.isBlank()) throw new ErroresRedes.Invalido("idExterno", "Elige una cuenta de la lista.");
        String id0 = idExterno.strip();
        var previa = repositorio.cuenta(id);
        if (previa.isPresent()) {
            Cuenta p = previa.get();
            if (p.red().equals(r) && p.idExterno().equals(id0)) return vista(p);
            throw new ErroresRedes.Conflicto("clave_reutilizada", "Esa solicitud ya se usó con otra cuenta. Vuelve a pulsar «Conectar».");
        }
        boolean pegado = tokenPegado != null && !tokenPegado.isBlank();
        if (!pegado && !redes.meta().tieneClave()) {
            throw new ErroresRedes.Invalido("credencial", "El servidor no tiene un token de Meta configurado. Pega el token de System User.");
        }
        CuentaDelToken elegida = vistas(r, tokenDe(tokenPegado)).stream().filter(v -> v.idExterno().equals(id0)).findFirst()
                .orElseThrow(() -> new ErroresRedes.Invalido("idExterno", "Esa cuenta no está entre las que ve el token."));
        return guardar(id, elegida);
    }

    private String redConectable(String red) {
        String r = red == null ? "" : red.strip().toUpperCase();
        if (!REDES_CONECTABLES.contains(r)) throw new ErroresRedes.Invalido("red", "Elige Instagram o Facebook.");
        return r;
    }

    private List<CuentaDelToken> vistas(String red, String tokenSistema) {
        if (tokenSistema == null || tokenSistema.strip().length() < 20) {
            throw new ErroresRedes.Invalido("credencial", "El token está incompleto. Pega el token de System User completo.");
        }
        try {
            return meta.cuentas(red, tokenSistema.strip());
        } catch (ConexionMeta.FalloMeta e) {
            throw new ErroresRedes.NoDisponible(e.getMessage());
        }
    }

    private UUID idDe(String clave) {
        try {
            return UUID.fromString(clave);
        } catch (RuntimeException e) {
            throw new ErroresRedes.Invalido("Idempotency-Key", "Falta la clave de la solicitud. Recarga la página.");
        }
    }

    /** Alta o reconexión: una cuenta ya conocida recupera su fila (misma id) y vuelve a su interruptor. */
    private Vista guardar(UUID idNuevo, CuentaDelToken elegida) {
        String red = elegida.red();
        String idExterno = elegida.idExterno();
        Cuenta guardada = revisiones.cambio(revision -> {
            Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            var existente = repositorio.cuenta(red, idExterno);
            String cifrada = cifrado.guardar(elegida.tokenPagina(), red, idExterno);
            if (existente.isPresent()) {
                Cuenta e = existente.get();
                if (!e.tombstone() && !"REQUIERE_RECONEXION".equals(e.estado())) {
                    throw new ErroresRedes.Conflicto("cuenta_ya_conectada", "Esa cuenta ya está conectada.");
                }
                // Reconectar no enciende lo que el equipo había apagado: vuelve a como estaba el interruptor.
                boolean encendida = e.activa() && !e.tombstone();
                Cuenta n = new Cuenta(e.id(), red, idExterno, elegida.usuario(), encendida ? "ACTIVA" : "PAUSADA", cifrada, "r1",
                        null, false, e.limites(), encendida, e.sondeo(), revision, null, null, false, e.creadaEn(), ahora,
                        elegida.paginaId());
                repositorio.actualizar(n);
                auditar(Acciones.RED_CUENTA_CONECTADA, n, "reconexion");
                return n;
            }
            // Una cuenta nueva nace apagada: el equipo la enciende en la consola cuando está lista.
            Cuenta n = new Cuenta(idNuevo, red, idExterno, elegida.usuario(), "PAUSADA", cifrada, "r1", null, false,
                    limitesIniciales(), false, false, revision, null, null, false, ahora, ahora, elegida.paginaId());
            repositorio.insertar(n);
            auditar(Acciones.RED_CUENTA_CONECTADA, n, "token");
            return n;
        });
        return vista(suscribir(guardada, elegida.tokenPagina()));
    }

    /** Suscribe la Página; si Meta no deja, la cuenta queda conectada con el aviso (webhook_suscrito=false). */
    private Cuenta suscribir(Cuenta c, String tokenPagina) {
        boolean ok;
        try {
            ok = meta.suscribirWebhooks(c.idPagina(), tokenPagina);
        } catch (RuntimeException e) {
            log.warn("redes.cuenta: no se pudo suscribir los webhooks de {}", c);
            ok = false;
        }
        final boolean suscrito = ok;
        if (suscrito == c.webhookSuscrito()) return c;
        return revisiones.cambio(revision -> {
            Cuenta n = repositorio.cuenta(c.id()).orElse(c);
            Cuenta m = new Cuenta(n.id(), n.red(), n.idExterno(), n.usuario(), n.estado(), n.credencialCifrada(), n.kid(),
                    n.venceEn(), suscrito, n.limites(), n.activa(), n.sondeo(), revision, n.saludVerificadaEn(),
                    n.ultimoError(), n.tombstone(), n.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS),
                    n.idPagina());
            repositorio.actualizar(m);
            return m;
        });
    }

    // ------------------------------------------------------------------ gobernar

    /** El interruptor por cuenta: deja de contestar, y el portero lo sabe en ≤ 60 s. */
    public Vista pausar(UUID id) {
        return cambiarEstado(id, "PAUSADA", Acciones.RED_CUENTA_PAUSADA, Set.of("ACTIVA", "LIMITADA", "PAUSADA"));
    }

    public Vista reanudar(UUID id) {
        Cuenta c = buscar(id);
        if ("REQUIERE_RECONEXION".equals(c.estado())) {
            throw new ErroresRedes.Conflicto("requiere_reconexion", "Esta cuenta necesita reconectarse antes de encenderla.");
        }
        return cambiarEstado(id, "ACTIVA", Acciones.RED_CUENTA_REANUDADA, Set.of("ACTIVA", "LIMITADA", "PAUSADA"));
    }

    private Vista cambiarEstado(UUID id, String nuevo, String accion, Set<String> desde) {
        return revisiones.cambio(revision -> {
            Cuenta c = buscar(id);
            if (!desde.contains(c.estado()) || c.estado().equals(nuevo)) return vista(c);
            Cuenta n = new Cuenta(c.id(), c.red(), c.idExterno(), c.usuario(), nuevo, c.credencialCifrada(), c.kid(), c.venceEn(),
                    c.webhookSuscrito(), c.limites(), "ACTIVA".equals(nuevo), c.sondeo(), revision, c.saludVerificadaEn(), c.ultimoError(),
                    false, c.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS), c.idPagina());
            repositorio.actualizar(n);
            auditar(accion, n, null);
            return vista(n);
        });
    }

    /** Borra la credencial y deja la cuenta como tombstone para que el portero la quite. */
    public void desconectar(UUID id) {
        revisiones.<Void>cambio(revision -> {
            Cuenta c = buscar(id);
            Cuenta n = new Cuenta(c.id(), c.red(), c.idExterno(), c.usuario(), "PAUSADA", null, null, null, false, c.limites(),
                    c.activa(), c.sondeo(), revision, c.saludVerificadaEn(), null, true, c.creadaEn(),
                    reloj.instant().truncatedTo(ChronoUnit.MICROS), c.idPagina());
            repositorio.actualizar(n);
            auditar(Acciones.RED_CUENTA_DESCONECTADA, n, null);
            return null;
        });
    }

    void auditar(String accion, Cuenta c, String motivo) {
        // Nunca la credencial ni su cifrado.
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("red", c.red());
        detalle.put("usuario", c.usuario());
        detalle.put("estado", c.estado());
        detalle.put("revision", c.revision());
        auditoria.registrar(ACTOR, accion, ENTIDAD, c.id(), motivo, json.writeValueAsString(detalle));
    }
}
