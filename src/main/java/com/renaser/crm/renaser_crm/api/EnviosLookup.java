package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.AsistenteDetalle;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Historial de envíos para el detalle del asistente.
 *
 * <p><b>Solo lectura</b> sobre {@code envio_programado}, tabla de P1: es el dato que pide el
 * contrato del detalle y P1 no expone un puerto de consulta. Devuelve lista vacía si la tabla aún
 * no tiene nada. Anotado en {@code docs/P2-BITACORA.md}.
 */
@Component
public class EnviosLookup {

    private static final Logger log = LoggerFactory.getLogger(EnviosLookup.class);

    private static final String SQL = """
            select plantilla, enviar_en, estado
              from crm.envio_programado
             where asistente_id = ?
             order by enviar_en""";

    private final JdbcClient jdbc;

    public EnviosLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<AsistenteDetalle.Envio> deAsistente(UUID asistenteId) {
        try {
            return jdbc.sql(SQL)
                    .param(asistenteId)
                    .query((rs, fila) -> new AsistenteDetalle.Envio(
                            rs.getString("plantilla"),
                            rs.getObject("enviar_en", Instant.class),
                            rs.getString("estado")))
                    .list();
        } catch (RuntimeException e) {
            log.debug("No se pudo leer envio_programado: {}", e.getMessage());
            return List.of();
        }
    }
}
