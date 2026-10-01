package com.renaser.crm.renaser_crm.scheduling.application;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;

/**
 * Lo que la agenda necesita saber de la conversación para decidir si un recordatorio puede salir
 * como texto libre: hasta cuándo está abierta la ventana, lo último que se dijeron y de qué campaña
 * vino la persona.
 *
 * <p><b>Cruce de frontera consciente y de solo lectura</b>, como {@code policy.ConversacionLookup} y
 * {@code intake.RecordatorioInscripcion}: {@code conversacion}, {@code ventana_servicio} y
 * {@code mensaje} son de {@code whatsapp} (P1), {@code campana*} de {@code campanas}. Aquí no se
 * escribe nada. {@code ChannelPolicy} dice si la ventana está abierta, pero no hasta cuándo, y para
 * no apurar el final de la ventana hace falta el margen.
 */
@Component
public class LecturaConversacion {

    /** Lo mismo que mira {@code PersistentChannelPolicy}: la fila de {@code ventana_servicio}. */
    private static final String VENTANA_HASTA = """
            select v.expira_en from crm.ventana_servicio v
            join crm.conversacion c on c.id = v.conversacion_id
            where c.telefono_normalizado = ?""";

    private static final String ULTIMOS = """
            select m.direccion, m.texto from crm.mensaje m
            join crm.conversacion c on c.id = m.conversacion_id
            where c.telefono_normalizado = ? and m.texto is not null and m.texto <> ''
            order by m.creado_en desc limit ?""";

    private static final String CAMPANA = """
            select c.nombre from crm.campana_atribucion a
            join crm.campana c on c.id = a.campana_id
            where a.asistente_id = ? order by a.creado_en desc limit 1""";

    private final JdbcClient jdbc;

    public LecturaConversacion(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Fin de la ventana de servicio de ese teléfono; vacío si nunca nos escribió. */
    @Transactional(readOnly = true)
    public Optional<Instant> ventanaHasta(String telefonoE164) {
        return jdbc.sql(VENTANA_HASTA).param(telefonoE164)
                .query(Timestamp.class)
                .list().stream()
                .filter(Objects::nonNull)
                .map(Timestamp::toInstant)
                .max(Instant::compareTo);
    }

    /** Los últimos {@code n} mensajes con texto, del más viejo al más nuevo, recortados. */
    @Transactional(readOnly = true)
    public List<MensajeLibre.MensajeReciente> ultimosMensajes(String telefonoE164, int n) {
        List<MensajeLibre.MensajeReciente> recientes = new ArrayList<>(jdbc.sql(ULTIMOS)
                .param(telefonoE164).param(n)
                .query((rs, i) -> new MensajeLibre.MensajeReciente(rs.getString(1), recortar(rs.getString(2))))
                .list());
        java.util.Collections.reverse(recientes);
        return recientes;
    }

    /** Nombre de la campaña por la que llegó (la última); vacío si llegó por otro lado. */
    @Transactional(readOnly = true)
    public Optional<String> campana(UUID asistenteId) {
        if (asistenteId == null) {
            return Optional.empty();
        }
        return jdbc.sql(CAMPANA).param(asistenteId).query(String.class).optional();
    }

    private static String recortar(String texto) {
        String limpio = texto.replaceAll("\\s+", " ").strip();
        if (limpio.codePointCount(0, limpio.length()) <= MensajeLibre.MAX_TEXTO_MENSAJE) {
            return limpio;
        }
        return limpio.substring(0, limpio.offsetByCodePoints(0, MensajeLibre.MAX_TEXTO_MENSAJE - 1)) + "…";
    }
}
