package com.renaser.crm.renaser_crm.pagos;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;

/**
 * Un pago confirmado es una compra de Hotmart {@code APROBADA} o una orden del CRM {@code PAGADA} (specs/018). Es lo
 * único que cambió en el resto del CRM al llegar el núcleo de pagos: la política de entrada sigue igual.
 *
 * <p>Por JDBC y no por el repositorio: así ve lo que la misma transacción acaba de escribir y vaciar
 * a la base (el webhook asocia la compra y en seguida emite la entrada).
 */
@Service
class PagosConfirmadosCrm implements PagosConfirmados {

    private final JdbcClient jdbc;

    PagosConfirmadosCrm(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean tienePagoConfirmado(UUID asistenteId) {
        return jdbc.sql("select exists(select 1 from crm.compra_hotmart where asistente_id = ? and estado = 'APROBADA')"
                        + " or exists(select 1 from crm.orden_pago where asistente_id = ? and estado = 'PAGADA')")
                .params(asistenteId, asistenteId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean tienePagoPendiente(UUID asistenteId) {
        return !tienePagoConfirmado(asistenteId)
                && jdbc.sql("select exists(select 1 from crm.orden_pago where asistente_id = ? and estado = 'PENDIENTE'"
                                + " and vence_en > current_timestamp)")
                        .param(asistenteId).query(Boolean.class).single();
    }

    @Override
    public Optional<Boolean> hechoDePago(UUID asistenteId) {
        if (tienePagoConfirmado(asistenteId)) {
            return Optional.of(true);
        }
        boolean deshecho = jdbc.sql("""
                        select exists(select 1 from crm.compra_hotmart where asistente_id = ?
                                        and estado in ('REEMBOLSADA', 'CONTRACARGO', 'CANCELADA'))
                            or exists(select 1 from crm.orden_pago where asistente_id = ?
                                        and estado in ('REEMBOLSADA', 'ANULADA'))""")
                .params(asistenteId, asistenteId)
                .query(Boolean.class)
                .single();
        return deshecho ? Optional.of(false) : Optional.empty();
    }
}
