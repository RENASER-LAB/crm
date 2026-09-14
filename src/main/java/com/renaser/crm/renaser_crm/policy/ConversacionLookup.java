package com.renaser.crm.renaser_crm.policy;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Traduce teléfono → {@code conversacion.id}, que es lo que pide
 * {@code ChannelPolicy.ventanaAbierta(conversacionId)}.
 *
 * <p><b>Cruce de frontera consciente y de solo lectura.</b> {@code conversacion} es tabla de P1 y
 * {@code SolicitudEnvio} (contrato congelado, §2.4) solo lleva el teléfono; sin este lookup el
 * paso 4 del gate no se puede evaluar. P2 <b>no escribe</b> en esta tabla. Anotado en
 * {@code docs/P2-BITACORA.md}.
 */
@Component
public class ConversacionLookup {

    private static final String SQL = """
            select id from crm.conversacion where telefono_normalizado = ?""";

    private final JdbcClient jdbc;

    public ConversacionLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Optional<UUID> porTelefono(String telefonoNormalizado) {
        return jdbc.sql(SQL)
                .param(telefonoNormalizado)
                .query(UUID.class)
                .optional();
    }
}
