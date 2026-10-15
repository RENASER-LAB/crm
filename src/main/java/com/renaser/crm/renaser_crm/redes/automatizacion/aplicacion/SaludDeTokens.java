package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.OAuthMeta;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.databind.ObjectMapper;

/**
 * Verificación horaria de la salud del token de cada cuenta (specs/014, research R4):
 * <ul>
 *   <li>pregunta a Meta si la clave sigue sirviendo ({@code debug_token} o {@code /me});</li>
 *   <li>a 10 días o menos de vencer la renueva sola;</li>
 *   <li>si Meta la rechaza (190/10/200: cambio de contraseña, permisos o rol quitado, vencida) la cuenta pasa a
 *       {@code REQUIERE_RECONEXION} con el motivo en llano, queda en la auditoría como aviso y el portero la
 *       deja de usar en ≤ 60 s (sube la revisión del catálogo).</li>
 * </ul>
 * Un fallo de red de Meta no cambia el estado: se vuelve a intentar en la hora siguiente.
 */
@Service
public class SaludDeTokens {

    private static final Logger log = LoggerFactory.getLogger(SaludDeTokens.class);

    static final Duration RENOVAR_ANTES_DE = Duration.ofDays(10);
    static final String SISTEMA = "sistema";

    private final RepositorioRedes repositorio;
    private final Revisiones revisiones;
    private final CifradoRedes cifrado;
    private final OAuthMeta meta;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public SaludDeTokens(RepositorioRedes repositorio, Revisiones revisiones, CifradoRedes cifrado, OAuthMeta meta,
                         AuditoriaService auditoria, ObjectMapper json, Clock reloj) {
        this.repositorio = repositorio;
        this.revisiones = revisiones;
        this.cifrado = cifrado;
        this.meta = meta;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    /** Cada hora, en el minuto 5. {@code -} la apaga. */
    @Scheduled(cron = "${renaser.redes.automatizacion.salud-cron:0 5 * * * *}")
    public void verificarTodas() {
        for (Cuenta c : repositorio.cuentas(false)) {
            try {
                verificar(c.id());
            } catch (RuntimeException e) {
                // Una cuenta que falla no frena a las demás; nunca el detalle (podría repetir una clave).
                log.warn("redes.salud: no se pudo verificar {} ({})", c, e.getClass().getSimpleName());
            }
        }
    }

    /** Verifica una cuenta ahora; devuelve cómo quedó. */
    public Cuenta verificar(UUID id) {
        Cuenta c = repositorio.cuenta(id).filter(x -> !x.tombstone()).orElseThrow();
        if (c.credencialCifrada() == null) return c;
        String credencial;
        try {
            credencial = cifrado.leer(c.credencialCifrada(), c.red(), c.idExterno());
        } catch (CifradoDeTokens.Indescifrable e) {
            return requiereReconexion(c, "No se pudo leer la clave guardada: reconecta la cuenta.");
        }
        OAuthMeta.EstadoToken estado;
        try {
            estado = meta.depurar(c.red(), credencial);
        } catch (OAuthMeta.FalloOAuth e) {
            return anotar(c, c.estado(), "Meta no respondió en la última revisión.", false);
        }
        if (!estado.valido()) {
            return requiereReconexion(c, estado.motivo() != null ? estado.motivo()
                    : "Meta dice que la clave ya no sirve: reconecta la cuenta.");
        }
        Instant vence = estado.venceEn() != null ? estado.venceEn() : c.venceEn();
        if (vence != null && vence.isBefore(reloj.instant().plus(RENOVAR_ANTES_DE))) {
            try {
                OAuthMeta.CuentaAutorizada nueva = meta.ampliar(c.red(), c.idExterno(), c.usuario(), credencial);
                return renovada(c, nueva);
            } catch (OAuthMeta.FalloOAuth e) {
                return anotar(c, c.estado(), "No se pudo renovar la clave; se reintenta en la hora siguiente.", false);
            }
        }
        // Un vencimiento que Meta repite con segundos de diferencia no es un cambio: no sube la revisión del catálogo.
        boolean cambio = vence != null && (c.venceEn() == null
                || Duration.between(c.venceEn(), vence).abs().compareTo(Duration.ofDays(1)) > 0);
        return anotar(c, c.estado(), null, cambio, vence);
    }

    private Cuenta renovada(Cuenta c, OAuthMeta.CuentaAutorizada nueva) {
        return revisiones.cambio(revision -> {
            Cuenta v = repositorio.cuenta(c.id()).orElse(c);
            Cuenta n = new Cuenta(v.id(), v.red(), v.idExterno(), v.usuario(), v.estado(),
                    cifrado.guardar(nueva.credencial(), v.red(), v.idExterno()), v.kid(), nueva.venceEn(), v.webhookSuscrito(),
                    v.limites(), v.activa(), v.sondeo(), revision, reloj.instant().truncatedTo(ChronoUnit.MICROS), null,
                    false, v.creadaEn(), reloj.instant().truncatedTo(ChronoUnit.MICROS));
            repositorio.actualizar(n);
            return n;
        });
    }

    private Cuenta requiereReconexion(Cuenta c, String motivo) {
        if ("REQUIERE_RECONEXION".equals(c.estado())) return c;
        return revisiones.cambio(revision -> {
            Cuenta v = repositorio.cuenta(c.id()).orElse(c);
            Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            Cuenta n = new Cuenta(v.id(), v.red(), v.idExterno(), v.usuario(), "REQUIERE_RECONEXION", v.credencialCifrada(),
                    v.kid(), v.venceEn(), v.webhookSuscrito(), v.limites(), v.activa(), v.sondeo(), revision, ahora,
                    motivo, false, v.creadaEn(), ahora);
            repositorio.actualizar(n);
            Map<String, Object> detalle = new LinkedHashMap<>();
            detalle.put("red", n.red());
            detalle.put("usuario", n.usuario());
            detalle.put("revision", n.revision());
            auditoria.registrar(SISTEMA, Acciones.RED_CUENTA_RECONEXION, ConexionCuentas.ENTIDAD, n.id(), motivo,
                    json.writeValueAsString(detalle));
            log.warn("redes.salud: {} requiere reconexión", n);
            return n;
        });
    }

    private Cuenta anotar(Cuenta c, String estado, String error, boolean cambioDeVencimiento) {
        return anotar(c, estado, error, cambioDeVencimiento, c.venceEn());
    }

    /** Solo la huella de la verificación; sube la revisión únicamente si cambió algo que el portero ve. */
    private Cuenta anotar(Cuenta c, String estado, String error, boolean cambioDeVencimiento, Instant vence) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        Cuenta v = repositorio.cuenta(c.id()).orElse(c);
        Cuenta n = new Cuenta(v.id(), v.red(), v.idExterno(), v.usuario(), v.estado(), v.credencialCifrada(), v.kid(),
                cambioDeVencimiento ? vence : v.venceEn(), v.webhookSuscrito(), v.limites(), v.activa(), v.sondeo(),
                cambioDeVencimiento ? repositorio.revisionMaxima() + 1 : v.revision(), error == null ? ahora : v.saludVerificadaEn(),
                error, false, v.creadaEn(), v.actualizadaEn());
        repositorio.actualizar(n);
        return n;
    }
}
