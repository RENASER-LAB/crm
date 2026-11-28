package com.renaser.crm.renaser_crm.contactos;

import com.renaser.crm.renaser_crm.shared.ports.EtapaDeOportunidad;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** La etapa «Cita» de una persona al agendar (spec 040, FR-27): no pisa un {@code CLIENTE} ni un {@code PERDIDO} puesto después de su cita anterior. */
@Component
public class EtapaDeCita implements EtapaDeOportunidad {

    private final JdbcClient jdbc;
    private final EtapasManuales etapas;

    public EtapaDeCita(JdbcClient jdbc, EtapasManuales etapas) {
        this.jdbc = jdbc;
        this.etapas = etapas;
    }

    @Override
    public boolean marcarCita(String telefono, UUID eventoId, String autor, Instant citaPrevia) {
        var actual = jdbc.sql("select etapa, creado_en from crm.oportunidad_etapa where telefono_normalizado = ? and evento_id = ?")
                .params(telefono, eventoId).query((rs, n) -> new Object[] {rs.getString(1), rs.getTimestamp(2).toInstant()}).optional();
        if (actual.isPresent()) {
            String etapa = (String) actual.get()[0];
            Instant desde = (Instant) actual.get()[1];
            if (EtapasManuales.CLIENTE.equals(etapa)) return false;
            if (EtapasManuales.PERDIDO.equals(etapa) && citaPrevia != null && desde.isAfter(citaPrevia)) return false;
        }
        etapas.marcar(telefono, eventoId, EtapasManuales.CITA, "Agendó una cita", autor);
        return true;
    }
}
