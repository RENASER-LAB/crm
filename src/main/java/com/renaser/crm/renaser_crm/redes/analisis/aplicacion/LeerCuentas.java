package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.CuentaDeContenido;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedes;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;

/**
 * El trabajo de una lectura (spec 050, FR-004, FR-006, FR-009 a FR-011): lee de Meta cada cuenta, entera, y la guarda en una
 * transacción. Lo que Meta no dio queda nulo.
 *
 * <ul>
 *   <li>Una cuenta que falla conserva su última lectura buena y queda con su fallo apuntado: la pantalla lo dice (FR-009).</li>
 *   <li>Si Meta limita el uso, se detiene: las cuentas que faltan se leen en la próxima pasada (FR-011). Si la clave no sirve,
 *       también: seguir solo gastaría llamadas.</li>
 *   <li>La lectura termina {@code COMPLETA} si no falló ninguna de las que tocaban; {@code PARCIAL} si alguna sí; {@code FALLIDA}
 *       si ninguna se pudo leer.</li>
 *   <li>Nunca se registra la clave, ni el texto de una publicación, ni nada que no sea el código de Meta.</li>
 * </ul>
 */
@Service
public class LeerCuentas {

    private static final Logger log = LoggerFactory.getLogger(LeerCuentas.class);
    static final ZoneId LIMA = ZoneId.of("America/Lima");
    /** 12 meses (FR-004). */
    static final int DIAS_A_LEER = 365;
    private static final int LARGO_DEL_MOTIVO = 300;
    static final String MOTIVO_GENERAL = "La lectura de Meta falló. Se vuelve a intentar en la próxima pasada.";

    private final LectorDeContenido lector;
    private final RegistroDeLecturas lecturas;
    private final AlmacenDeContenido almacen;
    private final Clock reloj;
    private final CacheRedes clave;

    /** @param clave el estado de la clave que ya lee «Redes sociales» (FR-029 y FR-030) */
    public LeerCuentas(LectorDeContenido lector, RegistroDeLecturas lecturas, AlmacenDeContenido almacen, Clock reloj, CacheRedes clave) {
        this.clave = clave;
        this.lector = lector;
        this.lecturas = lecturas;
        this.almacen = almacen;
        this.reloj = reloj;
    }

    /**
     * Lee y termina la lectura {@code id}. Nunca lanza: lo que salga mal queda en el estado de la lectura.
     *
     * @param soloLasQueFaltanHoy la pasada programada salta las cuentas que hoy ya se leyeron enteras; «Actualizar ahora» las lee todas
     */
    public EstadoLectura leer(UUID id, boolean soloLasQueFaltanHoy) {
        try {
            return trabajar(id, soloLasQueFaltanHoy);
        } catch (RuntimeException e) {
            log.warn("redes.analisis la lectura falló ({})", e.getClass().getSimpleName());
            lecturas.terminar(id, EstadoLectura.FALLIDA, reloj.instant(), MOTIVO_GENERAL, null);
            return EstadoLectura.FALLIDA;
        }
    }

    private EstadoLectura trabajar(UUID id, boolean soloLasQueFaltanHoy) {
        Instant ahora = reloj.instant();
        LocalDate hoy = ahora.atZone(LIMA).toLocalDate();
        Instant inicioDelDia = hoy.atStartOfDay(LIMA).toInstant();
        Instant desde = ahora.minus(DIAS_A_LEER, ChronoUnit.DAYS);

        String avisoClave = avisoDeLaClave();
        List<CuentaDeContenido> cuentas;
        try {
            cuentas = lector.cuentas();
        } catch (FalloMeta e) {
            log.warn("redes.analisis no se pudo listar las cuentas: {}", e.codigo());
            return terminar(id, EstadoLectura.FALLIDA, paraPersonas(e), avisoClave);
        }
        String primerMotivo = null;
        int leidas = 0;
        int sinLeer = 0;
        boolean detenida = false;
        for (CuentaDeContenido cuenta : cuentas) {
            if (soloLasQueFaltanHoy && almacen.leidaDesde(cuenta.red(), cuenta.id(), inicioDelDia)) continue;
            if (detenida) {
                sinLeer++;
                continue;
            }
            try {
                almacen.guardarCuenta(cuenta, lector.publicaciones(cuenta, desde), hoy, ahora);
                leidas++;
            } catch (FalloMeta e) {
                sinLeer++;
                almacen.registrarFallo(cuenta, motivo(e), ahora);
                if (primerMotivo == null) primerMotivo = paraPersonas(e);
                log.warn("redes.analisis una cuenta de {} no se leyó: {}", cuenta.red(), e.codigo());
                detenida = e instanceof FalloMeta.NoDisponible n && n.esLimiteDeUso() || !(e instanceof FalloMeta.NoDisponible);
            } catch (RuntimeException e) {
                // Un fallo al guardar: la transacción ya deshizo todo lo de esta cuenta.
                sinLeer++;
                almacen.registrarFallo(cuenta, "No se pudo guardar la lectura de esta cuenta.", ahora);
                if (primerMotivo == null) primerMotivo = MOTIVO_GENERAL;
                log.warn("redes.analisis una cuenta de {} no se guardó ({})", cuenta.red(), e.getClass().getSimpleName());
            }
        }
        EstadoLectura estado = sinLeer == 0 ? EstadoLectura.COMPLETA : leidas == 0 ? EstadoLectura.FALLIDA : EstadoLectura.PARCIAL;
        log.info("redes.analisis lectura {} leidas={} sinLeer={}", estado, leidas, sinLeer);
        return terminar(id, estado, estado == EstadoLectura.FALLIDA ? primerMotivo : null, avisoClave);
    }

    private EstadoLectura terminar(UUID id, EstadoLectura estado, String motivo, String avisoClave) {
        lecturas.terminar(id, estado, reloj.instant(), motivo, avisoClave);
        return estado;
    }

    /** Lo que se ve de la clave ahora, para guardarlo con la lectura: la pantalla no vuelve a preguntarle a Meta. */
    private String avisoDeLaClave() {
        try {
            return AvisosDeClave.de(clave.estado(true), LIMA);
        } catch (RuntimeException e) {
            log.info("redes.analisis no se pudo ver el estado de la clave ({})", e.getClass().getSimpleName());
            return null;
        }
    }

    /** Una frase para la persona: sin el texto de Meta, que puede venir en inglés, ni la clave. */
    static String paraPersonas(FalloMeta e) {
        if (e instanceof FalloMeta.NoDisponible n) {
            return n.esLimiteDeUso() ? "Meta limitó las consultas. Se vuelve a intentar en la próxima pasada."
                    : "Meta no respondió. Se vuelve a intentar en la próxima pasada.";
        }
        return e.getMessage();
    }

    /** El mensaje de Meta ya viene sin la clave: lo borró {@code ClienteGraphMeta}. */
    private static String motivo(FalloMeta e) {
        String mensaje = e.getMessage() == null || e.getMessage().isBlank() ? "Meta no respondió." : e.getMessage();
        return mensaje.length() > LARGO_DEL_MOTIVO ? mensaje.substring(0, LARGO_DEL_MOTIVO) : mensaje;
    }
}
