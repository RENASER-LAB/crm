package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.pagos.PagoSinCupo;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * La red de seguridad de los cupos (specs/023): un pago confirmado que llegó sin cupo se devuelve con
 * {@link ProveedorPago#devolver} y la persona recibe un mensaje de disculpas.
 *
 * <p>Sin broker: la devolución queda como fila {@code PENDIENTE} en la misma transacción que reembolsa la orden. Sale al
 * confirmarse esa transacción (oyente {@code AFTER_COMMIT}) y, si la pasarela no respondió, una tarea la reintenta hasta
 * lograrla. Es idempotente: una devolución {@code HECHA} no se repite y el aviso se manda una sola vez.
 *
 * <p>Si la pasarela no sabe devolver ese método por API (CIP de PagoEfectivo, o una tarjeta sin su {@code transactionId}:
 * {@link ProveedorPago.DevolucionNoDisponible}) la devolución pasa a {@code EQUIPO}: queda a la vista y en la auditoría para
 * que una persona del equipo la haga a mano, no se reintenta y a la persona se le dice la verdad (que el equipo le devolverá
 * su pago).
 */
@Service
public class Devoluciones {

    private static final Logger log = LoggerFactory.getLogger(Devoluciones.class);
    private static final int MAX_INTENTOS = 20;

    private final JdbcClient jdbc;
    private final OrdenesPago ordenes;
    private final RegistroProveedores proveedores;
    private final CuentasCobro cuentas;
    private final AuditoriaService auditoria;
    private final AsistenteRepository asistentes;
    private final PoliticaDeCupos politicas;
    private final MensajeriaSaliente mensajeria;
    private final TransactionTemplate transaccion;
    private final Clock reloj;

    public Devoluciones(JdbcClient jdbc, OrdenesPago ordenes, RegistroProveedores proveedores,
                        CuentasCobro cuentas, AuditoriaService auditoria, AsistenteRepository asistentes, PoliticaDeCupos politicas, MensajeriaSaliente mensajeria,
                        PlatformTransactionManager transacciones, Clock reloj) {
        this.jdbc = jdbc;
        this.ordenes = ordenes;
        this.proveedores = proveedores;
        this.cuentas = cuentas;
        this.auditoria = auditoria;
        this.asistentes = asistentes;
        this.politicas = politicas;
        this.mensajeria = mensajeria;
        this.transaccion = new TransactionTemplate(transacciones);
        this.transaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.reloj = reloj;
    }

    /** Anota la devolución en la transacción de quien reembolsó la orden. Una por orden. */
    public void programar(OrdenPago orden, String motivo, Instant ahora) {
        jdbc.sql("insert into crm.devolucion (id, orden_id, motivo, estado, intentos, avisada, creada_en) "
                        + "values (?, ?, ?, 'PENDIENTE', 0, false, ?)")
                .params(UUID.randomUUID(), orden.id(), motivo, Timestamp.from(ahora)).update();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alLlegarPagoSinCupo(PagoSinCupo evento) {
        try {
            procesar(evento.ordenId());
        } catch (RuntimeException e) {
            // La tarea lo reintenta: la devolución quedó anotada.
            log.warn("pagos.devolucion_fallo orden={} causa={}", evento.ordenId(), e.toString());
        }
    }

    @Scheduled(fixedDelayString = "${renaser.pagos.devolver-intervalo-ms:60000}",
               initialDelayString = "${renaser.pagos.devolver-intervalo-ms:60000}")
    public int reintentar() {
        List<UUID> pendientes = jdbc.sql("select orden_id from crm.devolucion where (estado = 'PENDIENTE' or avisada = false) "
                + "and intentos < ? order by creada_en limit 50").param(MAX_INTENTOS).query(UUID.class).list();
        int hechas = 0;
        for (UUID orden : pendientes) {
            try {
                if (procesar(orden)) {
                    hechas++;
                }
            } catch (RuntimeException e) {
                log.warn("pagos.devolucion_fallo orden={} causa={}", orden, e.toString());
            }
        }
        return hechas;
    }

    /** @return si la devolución quedó hecha y avisada */
    public boolean procesar(UUID ordenId) {
        return Boolean.TRUE.equals(transaccion.execute(t -> {
            var fila = jdbc.sql("select estado, avisada, motivo from crm.devolucion where orden_id = ? for update")
                    .param(ordenId).query((rs, n) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)})
                    .optional();
            OrdenPago orden = ordenes.paraActualizar(ordenId).orElse(null);
            if (fila.isEmpty() || orden == null) {
                return false;
            }
            Instant ahora = reloj.instant();
            if ("PENDIENTE".equals(fila.get()[0])) {
                try {
                    proveedores.exigir(orden.proveedor()).devolver(orden,
                            cuentas.porId(orden.cuentaCobroId()).orElseThrow(), fila.get()[2]);
                } catch (ProveedorPago.DevolucionNoDisponible paraElEquipo) {
                    jdbc.sql("update crm.devolucion set estado = 'EQUIPO' where orden_id = ?").param(ordenId).update();
                    auditoria.registrarSiempre(EntregaDePago.ACTOR, Acciones.DEVOLUCION_PARA_EL_EQUIPO, "ORDEN_PAGO",
                            orden.id(), "DEVOLVER A MANO", paraElEquipo.getMessage());
                    log.warn("pagos.devolucion_para_el_equipo orden={} codigo={} causa={}", orden.id(), orden.codigo(),
                            paraElEquipo.getMessage());
                    fila.get()[0] = "EQUIPO";
                } catch (RuntimeException e) {
                    jdbc.sql("update crm.devolucion set intentos = intentos + 1 where orden_id = ?").param(ordenId).update();
                    log.warn("pagos.devolucion_pasarela orden={} causa={}", ordenId, e.toString());
                    return false;
                }
                if (!"EQUIPO".equals(fila.get()[0])) {
                    jdbc.sql("update crm.devolucion set estado = 'HECHA', hecha_en = ? where orden_id = ?")
                            .params(Timestamp.from(ahora), ordenId).update();
                    log.info("pagos.devuelto orden={} codigo={} motivo={}", orden.id(), orden.codigo(), fila.get()[2]);
                }
            }
            Boolean yaAvisada = jdbc.sql("select avisada from crm.devolucion where orden_id = ?").param(ordenId)
                    .query(Boolean.class).single();
            if (!yaAvisada) {
                boolean avisada = avisar(orden, ahora, "EQUIPO".equals(estadoActual(ordenId)));
                jdbc.sql("update crm.devolucion set avisada = ?, intentos = intentos + ? where orden_id = ?")
                        .params(avisada, avisada ? 0 : 1, ordenId).update();
                return avisada;
            }
            return true;
        }));
    }

    /** El mensaje de disculpas. @return {@code true} si ya no hay que reintentarlo (salió o no puede salir) */
    private boolean avisar(OrdenPago orden, Instant ahora, boolean aMano) {
        Asistente a = asistentes.findById(orden.asistenteId()).orElse(null);
        if (a == null) {
            return true;
        }
        String campana = politicas.de(orden.campanaId()).map(PoliticaDeCupos.Politica::nombre).orElse("la campaña");
        String moneda = orden.importe().moneda().getCurrencyCode();
        String monto = orden.importe().monto().toPlainString();
        String texto = aMano ? textoDevolucionDelEquipo(a.getNombre(), campana, moneda, monto)
                : textoDevolucion(a.getNombre(), campana, moneda, monto);
        ResultadoEnvio r = mensajeria.enviar(PeticionEnvio.texto(a.getId(), a.getTelefonoNormalizado(), texto,
                OrigenEnvio.A_PEDIDO).conClave("cupos:devolucion:" + orden.id(), ahora));
        log.info("pagos.devolucion_aviso orden={} estado={} motivo={}", orden.id(), r.estado(), r.motivo());
        // Una ventana cerrada no se arregla reintentando: nada proactivo fuera de ella.
        return r.estado() != ResultadoEnvio.Estado.FALLIDO && r.estado() != ResultadoEnvio.Estado.DIFERIDO;
    }

    public static String textoDevolucion(String nombre, String campana, String moneda, String monto) {
        String importe = ("PEN".equals(moneda) ? "S/ " : moneda + " ") + monto;
        return "Lo sentimos mucho, " + primerNombre(nombre) + ": tu pago llegó cuando los cupos de " + campana
                + " ya se habían llenado y no tenemos aforo. Te devolvimos tu pago de " + importe
                + " (puede tardar unos días en verse en tu cuenta). Te dejamos primero en la lista de espera: "
                + "si se libera un lugar, te aviso por aquí. Gracias por tu interés en RENASER 🙌.";
    }

    /** Cuando la pasarela no devuelve por API: honestidad, sin prometer un plazo que no controlamos. */
    public static String textoDevolucionDelEquipo(String nombre, String campana, String moneda, String monto) {
        String importe = ("PEN".equals(moneda) ? "S/ " : moneda + " ") + monto;
        return "Lo sentimos mucho, " + primerNombre(nombre) + ": tu pago llegó cuando los cupos de " + campana
                + " ya se habían llenado y no tenemos aforo. Tu pago de " + importe + " no se pierde: una persona del "
                + "equipo te lo devolverá y te avisa por aquí cuando esté hecho. Te dejamos primero en la lista de "
                + "espera: si se libera un lugar, te aviso. Gracias por tu interés en RENASER 🙌.";
    }

    private String estadoActual(UUID ordenId) {
        return jdbc.sql("select estado from crm.devolucion where orden_id = ?").param(ordenId).query(String.class).single();
    }

    private static String primerNombre(String nombre) {
        return nombre == null || nombre.isBlank() ? "" : nombre.strip().split("\\s+")[0];
    }
}
