package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Clock;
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
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ConexionMeta;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.databind.ObjectMapper;

/**
 * Verificación horaria de la salud del token de cada cuenta (specs/014, research R4 revisada). El token de Página
 * sacado de un System User no vence, así que <b>no hay renovación</b>: solo se pregunta a Meta si sigue sirviendo.
 * <ul>
 *   <li>si Meta lo rechaza (190/10/200: el System User perdió el permiso o la Página, o se revocó el token) la cuenta
 *       pasa a {@code REQUIERE_RECONEXION} con el motivo en llano, queda en la auditoría como aviso y el portero la
 *       deja de usar en ≤ 60 s (sube la revisión del catálogo);</li>
 *   <li>un fallo de red de Meta no cambia el estado: se vuelve a intentar en la hora siguiente.</li>
 * </ul>
 */
@Service
public class SaludDeTokens {

    private static final Logger log = LoggerFactory.getLogger(SaludDeTokens.class);

    static final String SISTEMA = "sistema";

    private final RepositorioRedes repositorio;
    private final Revisiones revisiones;
    private final CifradoRedes cifrado;
    private final ConexionMeta meta;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public SaludDeTokens(RepositorioRedes repositorio, Revisiones revisiones, CifradoRedes cifrado, ConexionMeta meta,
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
        ConexionMeta.EstadoToken estado;
        try {
            estado = meta.verificar(c.red(), c.idExterno(), credencial);
        } catch (ConexionMeta.FalloMeta e) {
            return anotar(c, "Meta no respondió en la última revisión.");
        }
        if (!estado.valido()) {
            return requiereReconexion(c, estado.motivo() != null ? estado.motivo()
                    : "Meta dice que el token ya no sirve: reconecta la cuenta.");
        }
        return anotar(c, null);
    }

    private Cuenta requiereReconexion(Cuenta c, String motivo) {
        if ("REQUIERE_RECONEXION".equals(c.estado())) return c;
        return revisiones.cambio(revision -> {
            Cuenta v = repositorio.cuenta(c.id()).orElse(c);
            Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            Cuenta n = new Cuenta(v.id(), v.red(), v.idExterno(), v.usuario(), "REQUIERE_RECONEXION", v.credencialCifrada(),
                    v.kid(), v.venceEn(), v.webhookSuscrito(), v.limites(), v.activa(), v.sondeo(), revision, ahora,
                    motivo, false, v.creadaEn(), ahora, v.idPagina());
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

    /** Solo la huella de la verificación; no sube la revisión del catálogo: el portero no ve nada distinto. */
    private Cuenta anotar(Cuenta c, String error) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        Cuenta v = repositorio.cuenta(c.id()).orElse(c);
        Cuenta n = new Cuenta(v.id(), v.red(), v.idExterno(), v.usuario(), v.estado(), v.credencialCifrada(), v.kid(),
                v.venceEn(), v.webhookSuscrito(), v.limites(), v.activa(), v.sondeo(), v.revision(),
                error == null ? ahora : v.saludVerificadaEn(), error, false, v.creadaEn(), v.actualizadaEn(), v.idPagina());
        repositorio.actualizar(n);
        return n;
    }
}
