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
import com.renaser.crm.renaser_crm.pagos.PagoDuplicado;
import com.renaser.crm.renaser_crm.pagos.PagoSinCupo;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Devolver un cobro que no debía quedarse (specs/023): el de un pago que llegó sin cupo (red de seguridad) o el segundo cobro
 * de un pago hecho por dos caminos (Yape y luego el link, CIP más tarjeta).
 *
 * <p>Sin broker: la devolución queda como fila {@code PENDIENTE} en la misma transacción que la decide. Sale al confirmarse esa
 * transacción (oyente {@code AFTER_COMMIT}) y, si la pasarela no respondió, una tarea la reintenta. Es idempotente: una
 * devolución {@code HECHA} no se repite y el aviso se manda una sola vez.
 *
 * <p>Pasa a {@code EQUIPO} (visible, auditada, sin más reintentos) si la pasarela no sabe devolver ese método por API (CIP de
 * PagoEfectivo, tarjeta sin su {@code transactionId}: {@link ProveedorPago.DevolucionNoDisponible}) o si se agotaron los
 * intentos: nunca queda {@code PENDIENTE} para siempre. A la persona se le dice la verdad (que el equipo le devolverá su pago).
 */
@Service
public class Devoluciones {

    private static final Logger log = LoggerFactory.getLogger(Devoluciones.class);
    static final int MAX_INTENTOS = 20;
    public static final String SIN_CUPO = "SIN_CUPO";
    public static final String PAGO_DUPLICADO = "PAGO_DUPLICADO";

    private record Fila(UUID id, UUID ordenId, String motivo, String estado, boolean avisada, int intentos, String medio,
                        String operacion, String compra, Instant pagadaEn) {
    }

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
                        CuentasCobro cuentas, AuditoriaService auditoria, AsistenteRepository asistentes,
                        PoliticaDeCupos politicas, MensajeriaSaliente mensajeria,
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

    /** El cobro con que se pagó la orden llegó sin cupo: se devuelve. Se anota en la transacción de quien lo decidió. */
    public void programar(OrdenPago orden, String motivo, Instant ahora) {
        insertar(orden, motivo, orden.medio(), orden.numeroOperacion(), orden.yapeCompra(), orden.pagadaEn(), ahora);
    }

    /** Un segundo cobro de una orden que ya estaba pagada: lo que se devuelve es ESE cobro, no el primero. */
    public void programarDuplicado(OrdenPago orden, AvisoPago aviso, Instant ahora) {
        String compra = "YAPE".equalsIgnoreCase(aviso.medio()) && aviso.idAviso() != null
                && aviso.idAviso().startsWith("YAPE:") ? aviso.idAviso().split(":")[1] : null;
        insertar(orden, PAGO_DUPLICADO, aviso.medio(), aviso.numeroOperacion(), compra, aviso.ocurridoEn(), ahora);
    }

    private void insertar(OrdenPago orden, String motivo, String medio, String operacion, String compra, Instant pagadaEn,
                          Instant ahora) {
        String clave = orden.id() + ":" + (operacion == null ? "-" : operacion);
        if (jdbc.sql("select count(*) from crm.devolucion where clave = ?").param(clave).query(Long.class).single() > 0) {
            return;
        }
        jdbc.sql("insert into crm.devolucion (id, orden_id, clave, motivo, medio, numero_operacion, compra, pagada_en, "
                        + "estado, intentos, avisada, creada_en) values (?, ?, ?, ?, ?, ?, ?, ?, 'PENDIENTE', 0, false, ?)")
                .params(UUID.randomUUID(), orden.id(), clave, motivo, medio, operacion, compra,
                        pagadaEn == null ? null : Timestamp.from(pagadaEn), Timestamp.from(ahora)).update();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alLlegarPagoSinCupo(PagoSinCupo evento) {
        procesarDeLaOrden(evento.ordenId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alLlegarPagoDuplicado(PagoDuplicado evento) {
        procesarDeLaOrden(evento.ordenId());
    }

    private void procesarDeLaOrden(UUID ordenId) {
        for (UUID id : jdbc.sql("select id from crm.devolucion where orden_id = ? and (estado = 'PENDIENTE' or avisada = false)")
                .param(ordenId).query(UUID.class).list()) {
            try {
                procesar(id);
            } catch (RuntimeException e) {
                // La tarea lo reintenta: la devolución quedó anotada.
                log.warn("pagos.devolucion_fallo devolucion={} causa={}", id, e.toString());
            }
        }
    }

    @Scheduled(fixedDelayString = "${renaser.pagos.devolver-intervalo-ms:60000}",
               initialDelayString = "${renaser.pagos.devolver-intervalo-ms:60000}")
    public int reintentar() {
        int hechas = 0;
        for (UUID id : jdbc.sql("select id from crm.devolucion where (estado = 'PENDIENTE' or avisada = false) "
                + "and intentos <= ? order by creada_en limit 50").param(MAX_INTENTOS).query(UUID.class).list()) {
            try {
                if (procesar(id)) {
                    hechas++;
                }
            } catch (RuntimeException e) {
                log.warn("pagos.devolucion_fallo devolucion={} causa={}", id, e.toString());
            }
        }
        return hechas;
    }

    /** @return si la devolución quedó atendida (hecha o pasada al equipo) y avisada */
    public boolean procesar(UUID devolucionId) {
        return Boolean.TRUE.equals(transaccion.execute(t -> {
            Fila fila = jdbc.sql("select id, orden_id, motivo, estado, avisada, intentos, medio, numero_operacion, compra, "
                            + "pagada_en from crm.devolucion where id = ? for update")
                    .param(devolucionId).query((rs, n) -> new Fila(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getString(3), rs.getString(4), rs.getBoolean(5), rs.getInt(6), rs.getString(7),
                            rs.getString(8), rs.getString(9),
                            rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant()))
                    .optional().orElse(null);
            OrdenPago orden = fila == null ? null : ordenes.porId(fila.ordenId()).orElse(null);
            if (orden == null) {
                return false;
            }
            Instant ahora = reloj.instant();
            String estado = fila.estado();
            if ("PENDIENTE".equals(estado)) {
                estado = devolver(fila, orden, ahora);
                if ("PENDIENTE".equals(estado)) {
                    return false;
                }
            }
            if (!fila.avisada()) {
                boolean avisada = avisar(orden, fila, "EQUIPO".equals(estado), ahora);
                jdbc.sql("update crm.devolucion set avisada = ?, intentos = intentos + ? where id = ?")
                        .params(avisada, avisada ? 0 : 1, devolucionId).update();
                return avisada;
            }
            return true;
        }));
    }

    /** Intenta devolver con la pasarela. @return el estado en que queda: HECHA, EQUIPO o PENDIENTE (a reintentar) */
    private String devolver(Fila fila, OrdenPago orden, Instant ahora) {
        OrdenPago aDevolver = orden.comoCobro(fila.medio(), fila.operacion(), fila.pagadaEn(), fila.compra());
        try {
            proveedores.exigir(orden.proveedor()).devolver(aDevolver, cuentas.porId(orden.cuentaCobroId()).orElseThrow(),
                    fila.motivo());
        } catch (ProveedorPago.DevolucionNoDisponible paraElEquipo) {
            return alEquipo(fila, orden, paraElEquipo.getMessage());
        } catch (RuntimeException e) {
            int intentos = fila.intentos() + 1;
            jdbc.sql("update crm.devolucion set intentos = ? where id = ?").params(intentos, fila.id()).update();
            log.warn("pagos.devolucion_pasarela devolucion={} intento={} causa={}", fila.id(), intentos, e.toString());
            if (intentos >= MAX_INTENTOS) {
                return alEquipo(fila, orden, "La pasarela no devolvió tras " + intentos + " intentos: " + e.getMessage());
            }
            return "PENDIENTE";
        }
        jdbc.sql("update crm.devolucion set estado = 'HECHA', hecha_en = ? where id = ?")
                .params(Timestamp.from(ahora), fila.id()).update();
        log.info("pagos.devuelto orden={} codigo={} motivo={}", orden.id(), orden.codigo(), fila.motivo());
        return "HECHA";
    }

    private String alEquipo(Fila fila, OrdenPago orden, String causa) {
        jdbc.sql("update crm.devolucion set estado = 'EQUIPO' where id = ?").param(fila.id()).update();
        auditoria.registrarSiempre(EntregaDePago.ACTOR, Acciones.DEVOLUCION_PARA_EL_EQUIPO, "ORDEN_PAGO", orden.id(),
                "DEVOLVER A MANO", causa);
        log.warn("pagos.devolucion_para_el_equipo orden={} codigo={} causa={}", orden.id(), orden.codigo(), causa);
        return "EQUIPO";
    }

    /** El mensaje a la persona. @return {@code true} si ya no hay que reintentarlo (salió o no puede salir) */
    private boolean avisar(OrdenPago orden, Fila fila, boolean aMano, Instant ahora) {
        Asistente a = asistentes.findById(orden.asistenteId()).orElse(null);
        if (a == null) {
            return true;
        }
        String campana = politicas.de(orden.campanaId()).map(PoliticaDeCupos.Politica::nombre).orElse("la campaña");
        String moneda = orden.importe().moneda().getCurrencyCode();
        String monto = orden.importe().monto().toPlainString();
        String texto = PAGO_DUPLICADO.equals(fila.motivo())
                ? textoDuplicado(a.getNombre(), campana, moneda, monto, aMano)
                : aMano ? textoDevolucionDelEquipo(a.getNombre(), campana, moneda, monto)
                : textoDevolucion(a.getNombre(), campana, moneda, monto);
        ResultadoEnvio r = mensajeria.enviar(PeticionEnvio.texto(a.getId(), a.getTelefonoNormalizado(), texto,
                OrigenEnvio.A_PEDIDO).conClave("cupos:devolucion:" + fila.id(), ahora));
        log.info("pagos.devolucion_aviso devolucion={} estado={} motivo={}", fila.id(), r.estado(), r.motivo());
        // Una ventana cerrada no se arregla reintentando: nada proactivo fuera de ella.
        return r.estado() != ResultadoEnvio.Estado.FALLIDO && r.estado() != ResultadoEnvio.Estado.DIFERIDO;
    }

    public static String textoDevolucion(String nombre, String campana, String moneda, String monto) {
        String importe = importe(moneda, monto);
        return "Lo sentimos mucho, " + primerNombre(nombre) + ": tu pago llegó cuando los cupos de " + campana
                + " ya se habían llenado y no tenemos aforo. Te devolvimos tu pago de " + importe
                + " (puede tardar unos días en verse en tu cuenta). Te dejamos primero en la lista de espera: "
                + "si se libera un lugar, te aviso por aquí. Gracias por tu interés en RENASER 🙌.";
    }

    /** Cuando la pasarela no devuelve por API: honestidad, sin prometer un plazo que no controlamos. */
    public static String textoDevolucionDelEquipo(String nombre, String campana, String moneda, String monto) {
        String importe = importe(moneda, monto);
        return "Lo sentimos mucho, " + primerNombre(nombre) + ": tu pago llegó cuando los cupos de " + campana
                + " ya se habían llenado y no tenemos aforo. Tu pago de " + importe + " no se pierde: una persona del "
                + "equipo te lo devolverá y te avisa por aquí cuando esté hecho. Te dejamos primero en la lista de "
                + "espera: si se libera un lugar, te aviso. Gracias por tu interés en RENASER 🙌.";
    }

    /** Pagó dos veces por dos caminos: su entrada sigue vigente y el segundo cobro vuelve a ella. */
    public static String textoDuplicado(String nombre, String campana, String moneda, String monto, boolean aMano) {
        String importe = importe(moneda, monto);
        return primerNombre(nombre) + ", notamos que pagaste dos veces tu entrada de " + campana + ". Tu entrada sigue "
                + "vigente. " + (aMano
                ? "Una persona del equipo te devolverá el segundo pago de " + importe + " y te avisa por aquí cuando esté hecho."
                : "Te devolvimos el segundo pago de " + importe + " (puede tardar unos días en verse en tu cuenta).")
                + " Gracias por tu paciencia 🙌.";
    }

    private static String importe(String moneda, String monto) {
        return ("PEN".equals(moneda) ? "S/ " : moneda + " ") + monto;
    }

    private static String primerNombre(String nombre) {
        return nombre == null || nombre.isBlank() ? "" : nombre.strip().split("\\s+")[0];
    }

    /** Para pruebas: las devoluciones de una orden y su estado. */
    public List<String> estadosDe(UUID ordenId) {
        return jdbc.sql("select estado from crm.devolucion where orden_id = ? order by creada_en")
                .param(ordenId).query(String.class).list();
    }
}
