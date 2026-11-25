package com.renaser.crm.renaser_crm.clientes.aplicacion;

import com.renaser.crm.renaser_crm.clientes.dominio.ClienteDeMarca;
import com.renaser.crm.renaser_crm.clientes.dominio.OrigenDeCliente;
import com.renaser.crm.renaser_crm.pagos.PagoConfirmado;
import com.renaser.crm.renaser_crm.shared.ports.MarcaClienteAlPagar;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * «Al confirmarse el pago, marcar como cliente de la marca» (spec 040, C8, decisión del dueño). Es una opción <b>por campaña</b>
 * ({@code campana.marcar_cliente_al_pagar}): sin valor puesto vale lo que dice el acceso (activada en las campañas de pago o VIP, apagada en las
 * gratuitas); la consola la cambia por campaña. Cuando se confirma un pago nuevo de una campaña que la tiene, se crea o actualiza la fila de
 * {@code cliente_marca} con la marca del evento, el programa = nombre de la campaña, la fecha del pago y origen {@code PAGO}, y se sincroniza al bot
 * como las demás altas.
 *
 * <p><b>Nunca retroactivo ni destructivo</b>: solo reacciona a pagos nuevos, y un reembolso no quita al cliente sin una acción humana.
 */
@Service
public class ClienteAlPagar implements MarcaClienteAlPagar {

    private static final Logger log = LoggerFactory.getLogger(ClienteAlPagar.class);
    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    private final JdbcClient jdbc;
    private final GestionClientes clientes;
    private final Clock reloj;

    public ClienteAlPagar(JdbcClient jdbc, GestionClientes clientes, Clock reloj) {
        this.jdbc = jdbc;
        this.clientes = clientes;
        this.reloj = reloj;
    }

    /** ¿La campaña marca clientes al pagar? Lo puesto a mano manda; si no, se deduce del acceso. */
    @Override
    @Transactional(readOnly = true)
    public boolean activaEn(UUID campanaId) {
        return jdbc.sql("select marcar_cliente_al_pagar, acceso from crm.campana where id = ?").param(campanaId)
                .query((rs, n) -> {
                    boolean valor = rs.getBoolean(1);
                    return rs.wasNull() ? "PAGO".equals(rs.getString(2)) : valor;
                }).optional().orElse(false);
    }

    @Override
    @Transactional
    public void fijar(UUID campanaId, boolean activa) {
        jdbc.sql("update crm.campana set marcar_cliente_al_pagar = ? where id = ?").params(activa, campanaId).update();
    }

    /** Después de confirmarse el pago: si falla, el pago y la entrega ya quedaron; solo se anota. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alConfirmarse(PagoConfirmado pago) {
        try {
            if (!activaEn(pago.campanaId())) return;
            Optional<String> programa = jdbc.sql("select nombre from crm.campana where id = ?").param(pago.campanaId()).query(String.class).optional();
            Optional<UUID> marca = jdbc.sql("select marca_id from crm.evento where id = ?").param(pago.eventoId()).query(UUID.class).optional();
            Optional<String> telefono = jdbc.sql("select telefono_normalizado from crm.asistente where id = ?").param(pago.asistenteId())
                    .query(String.class).optional();
            if (programa.isEmpty() || marca.isEmpty() || telefono.isEmpty()) return;
            LocalDate fechaDePago = jdbc.sql("select pagada_en from crm.orden_pago where id = ?").param(pago.ordenId()).query(java.sql.Timestamp.class)
                    .optional().map(t -> LocalDate.ofInstant(t.toInstant(), LIMA)).orElse(LocalDate.ofInstant(reloj.instant(), LIMA));
            String nombre = programa.get().length() > ClienteDeMarca.PROGRAMA_MAXIMO ? programa.get().substring(0, ClienteDeMarca.PROGRAMA_MAXIMO) : programa.get();
            clientes.poner(marca.get(), telefono.get(), nombre, fechaDePago, null, OrigenDeCliente.PAGO, pago.campanaId(), "pago");
        } catch (RuntimeException e) {
            log.warn("cliente.al_pagar_no_marcado orden={} causa={}", pago.ordenId(), e.toString());
        }
    }
}
