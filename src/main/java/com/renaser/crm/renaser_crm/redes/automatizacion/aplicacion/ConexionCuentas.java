package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.automatizacion.AutomatizacionProperties;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.OAuthMeta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.OAuthMeta.CuentaAutorizada;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.databind.ObjectMapper;

/**
 * Conectar, pausar, reanudar y desconectar las cuentas de red (specs/014). Dos caminos para conectar, el mismo
 * resultado:
 * <ul>
 *   <li><b>la clave existente</b> de larga duración que ya tiene el dueño: se valida con Meta y se guarda
 *       cifrada (AES-GCM);</li>
 *   <li><b>OAuth de Meta</b>: la persona autoriza, el CRM canjea el código ({@code ClienteOAuthMeta}).</li>
 * </ul>
 * La credencial nunca sale en claro: ni a la consola, ni a un registro, ni a la auditoría. Hacia el portero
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
                        boolean activa, boolean sondeo, long revision) {
    }

    private final RepositorioRedes repositorio;
    private final Revisiones revisiones;
    private final CifradoRedes cifrado;
    private final OAuthMeta meta;
    private final EstadosOAuth estados;
    private final AuditoriaService auditoria;
    private final AutomatizacionProperties propiedades;
    private final ObjectMapper json;
    private final Clock reloj;

    public ConexionCuentas(RepositorioRedes repositorio, Revisiones revisiones, CifradoRedes cifrado, OAuthMeta meta,
                           EstadosOAuth estados, AuditoriaService auditoria, AutomatizacionProperties propiedades,
                           ObjectMapper json, Clock reloj) {
        this.repositorio = repositorio;
        this.revisiones = revisiones;
        this.cifrado = cifrado;
        this.meta = meta;
        this.estados = estados;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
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
                c.webhookSuscrito(), c.saludVerificadaEn(), limites(c.limites()), c.activa(), c.sondeo(), c.revision());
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
                    c.ultimoError(), false, c.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS));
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

    /**
     * Conecta con la clave de larga duración que ya tiene el dueño. {@code claveSolicitud} (UUIDv7 del
     * navegador) es el id de la cuenta: repetir con lo mismo devuelve la misma; con otra cuenta, 409.
     */
    public Vista conectarConClave(String claveSolicitud, String red, String idExterno, String usuario, String credencial,
                                  Instant venceEn) {
        UUID id = idDe(claveSolicitud);
        String r = red == null ? "" : red.strip().toUpperCase();
        Map<String, String> errores = new LinkedHashMap<>();
        if (!REDES_CONECTABLES.contains(r)) errores.put("red", "Elige Instagram o Facebook.");
        if (idExterno == null || idExterno.isBlank() || idExterno.length() > 64) errores.put("idExterno", "Escribe el id de la cuenta.");
        if (usuario == null || usuario.isBlank() || usuario.length() > 100) errores.put("usuario", "Escribe el nombre de la cuenta.");
        if (credencial == null || credencial.strip().length() < 20) errores.put("credencial", "Pega la clave de larga duración completa.");
        if (!errores.isEmpty()) throw new ErroresRedes.Invalido(errores);
        String id0 = idExterno.strip();
        String clave = credencial.strip();

        var previa = repositorio.cuenta(id);
        if (previa.isPresent()) {
            Cuenta p = previa.get();
            if (p.red().equals(r) && p.idExterno().equals(id0)) return vista(p);
            throw new ErroresRedes.Conflicto("clave_reutilizada", "Esa solicitud ya se usó con otra cuenta. Vuelve a pulsar «Conectar».");
        }
        OAuthMeta.EstadoToken estado;
        try {
            estado = meta.depurar(r, clave);
        } catch (OAuthMeta.FalloOAuth e) {
            throw new ErroresRedes.NoDisponible(e.getMessage());
        }
        if (!estado.valido()) {
            throw new ErroresRedes.Invalido("credencial", estado.motivo() != null ? estado.motivo()
                    : "Meta dice que esa clave no sirve. Genera una nueva.");
        }
        Instant vence = estado.venceEn() != null ? estado.venceEn() : venceEn;
        return guardar(id, r, id0, usuario.strip(), clave, vence, "clave");
    }

    private UUID idDe(String clave) {
        try {
            return UUID.fromString(clave);
        } catch (RuntimeException e) {
            throw new ErroresRedes.Invalido("Idempotency-Key", "Falta la clave de la solicitud. Recarga la página.");
        }
    }

    /** Alta o reconexión: una cuenta ya conocida recupera su fila (misma id) y vuelve a ACTIVA. */
    private Vista guardar(UUID idNuevo, String red, String idExterno, String usuario, String credencial, Instant vence,
                          String metodo) {
        Cuenta guardada = revisiones.cambio(revision -> {
            Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            var existente = repositorio.cuenta(red, idExterno);
            String cifrada = cifrado.guardar(credencial, red, idExterno);
            if (existente.isPresent()) {
                Cuenta e = existente.get();
                if (!e.tombstone() && !"REQUIERE_RECONEXION".equals(e.estado()) && "clave".equals(metodo)) {
                    throw new ErroresRedes.Conflicto("cuenta_ya_conectada", "Esa cuenta ya está conectada.");
                }
                // Reconectar no enciende lo que el equipo había apagado: vuelve a como estaba el interruptor.
                boolean encendida = e.activa() && !e.tombstone();
                Cuenta n = new Cuenta(e.id(), red, idExterno, usuario, encendida ? "ACTIVA" : "PAUSADA", cifrada, "r1", vence,
                        false, e.limites(), encendida, e.sondeo(), revision, null, null, false, e.creadaEn(), ahora);
                repositorio.actualizar(n);
                auditar(Acciones.RED_CUENTA_CONECTADA, n, "reconexion " + metodo);
                return n;
            }
            // Una cuenta nueva nace apagada: el equipo la enciende en la consola cuando está lista.
            Cuenta n = new Cuenta(idNuevo, red, idExterno, usuario, "PAUSADA", cifrada, "r1", vence, false,
                    limitesIniciales(), false, false, revision, null, null, false, ahora, ahora);
            repositorio.insertar(n);
            auditar(Acciones.RED_CUENTA_CONECTADA, n, metodo);
            return n;
        });
        return vista(suscribir(guardada, credencial));
    }

    /** Suscribe los webhooks; si Meta no deja, la cuenta queda conectada con el aviso (webhook_suscrito=false). */
    private Cuenta suscribir(Cuenta c, String credencial) {
        boolean ok;
        try {
            ok = meta.suscribirWebhooks(c.red(), c.idExterno(), credencial);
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
                    n.ultimoError(), n.tombstone(), n.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS));
            repositorio.actualizar(m);
            return m;
        });
    }

    // ------------------------------------------------------------------ OAuth

    public String iniciarOAuth(String red) {
        String r = red == null ? "" : red.strip().toUpperCase();
        if (!REDES_CONECTABLES.contains(r)) throw new RecursoNoEncontradoException("Esa red no se conecta por aquí.");
        try {
            return meta.urlAutorizacion(r, estados.nuevo(r));
        } catch (OAuthMeta.FalloOAuth e) {
            throw new ErroresRedes.NoDisponible(e.getMessage());
        }
    }

    /** Lo que se le dice a la persona al volver de Meta; en llano y sin claves. */
    public record Vuelta(boolean ok, String mensaje, int cuentas) {
    }

    public Vuelta vuelta(String codigo, String state, String errorDeMeta) {
        var red = estados.gastar(state);
        if (red.isEmpty()) return new Vuelta(false, "Ese enlace de conexión ya se usó o venció. Empieza de nuevo.", 0);
        if (errorDeMeta != null && !errorDeMeta.isBlank()) {
            return new Vuelta(false, "No diste el permiso en Meta, así que no se conectó nada.", 0);
        }
        try {
            List<CuentaAutorizada> autorizadas = meta.canjear(red.get(), codigo);
            List<Vista> hechas = new ArrayList<>();
            for (CuentaAutorizada a : autorizadas) {
                hechas.add(guardar(UUID.randomUUID(), a.red(), a.idExterno(), a.usuario(), a.credencial(), a.venceEn(), "oauth"));
            }
            return new Vuelta(true, hechas.size() == 1 ? "Se conectó " + hechas.get(0).usuario() + "."
                    : "Se conectaron " + hechas.size() + " cuentas.", hechas.size());
        } catch (OAuthMeta.FalloOAuth e) {
            return new Vuelta(false, e.getMessage(), 0);
        }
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
                    false, c.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS));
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
                    reloj.instant().truncatedTo(ChronoUnit.MICROS));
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
