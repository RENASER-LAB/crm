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
 *
 * <p><b>La columna es {@code send_at}.</b> Durante un tiempo esta consulta pidió {@code enviar_en},
 * que no existe: cada llamada lanzaba, el {@code catch} de abajo la silenciaba y el detalle de
 * <i>todos</i> los asistentes salía sin envíos — con 46 filas en la tabla. Es exactamente el riesgo
 * que advierte el comentario de {@code WhatsAppLector}: acoplarse a nombres de columna falla en
 * ejecución y no al compilar. Por eso {@code EnviosLookupIT} consulta contra el esquema real.
 */
@Component
public class EnviosLookup {

    private static final Logger log = LoggerFactory.getLogger(EnviosLookup.class);

    private static final String SQL = """
            select plantilla, send_at, estado
              from crm.envio_programado
             where asistente_id = ?
             order by send_at""";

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
                            com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, "send_at"),
                            rs.getString("estado")))
                    .list();
        } catch (RuntimeException e) {
            log.debug("No se pudo leer envio_programado: {}", e.getMessage());
            return List.of();
        }
    }
}
