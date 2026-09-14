package com.renaser.crm.renaser_crm.attendee;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code providerMessageId} → asistente. Lo necesita {@code EstadoEntregaActualizado}, que solo
 * trae el id del mensaje del proveedor.
 *
 * <p><b>Cruce de frontera consciente y de solo lectura</b> sobre tablas de P1
 * ({@code envio_programado}, {@code mensaje}, {@code conversacion}). P2 no escribe en ellas.
 * Anotado en {@code docs/P2-BITACORA.md}.
 */
@Component
public class ContactoLookup {

    private static final String POR_ENVIO = """
            select asistente_id from crm.envio_programado where provider_message_id = ?""";

    private static final String POR_MENSAJE = """
            select c.asistente_id from crm.mensaje m
              join crm.conversacion c on c.id = m.conversacion_id
             where m.provider_message_id = ? and c.asistente_id is not null""";

    private final JdbcClient jdbc;

    public ContactoLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Optional<UUID> asistenteDe(String providerMessageId) {
        if (providerMessageId == null || providerMessageId.isBlank()) {
            return Optional.empty();
        }
        Optional<UUID> porEnvio = jdbc.sql(POR_ENVIO).param(providerMessageId)
                .query(UUID.class).optional();
        if (porEnvio.isPresent()) {
            return porEnvio;
        }
        return jdbc.sql(POR_MENSAJE).param(providerMessageId).query(UUID.class).optional();
    }
}
