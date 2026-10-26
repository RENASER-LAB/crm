package com.renaser.crm.renaser_crm.pagos;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;

/**
 * Un pago confirmado es, por ahora, una compra de Hotmart {@code APROBADA}. Cuando exista la orden de
 * pago del CRM (specs/018), esta consulta suma sus órdenes {@code PAGADA} y nadie más cambia.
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
        return jdbc.sql("select exists(select 1 from crm.compra_hotmart where asistente_id = ? and estado = 'APROBADA')")
                .param(asistenteId)
                .query(Boolean.class)
                .single();
    }
}
