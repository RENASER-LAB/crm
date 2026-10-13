package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import org.springframework.beans.factory.ObjectProvider;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.PausaDelBot;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bot activo o en pausa ({@code bot_estado}, V15). Sin fila, activo: nada cambia hasta que alguien
 * lo pausa. Cada cambio queda en la auditoría con quién lo hizo.
 *
 * <p>Se lee en cada mensaje que entra. Es una fila por clave primaria: no merece caché, y así una
 * pausa vale desde el mensaje siguiente, también con más de una instancia.
 *
 * <p>Mientras el número lo atiende el bot nuevo (fase NUEVO de {@link RutaDeSalida}), el bot de Spring
 * también está en pausa: ni menú, ni respuestas del agente, ni el «¿seguimos?» de la inscripción a
 * medias. No toca {@code bot_estado}: con RETORNO o LEGADO vuelve a hablar solo.
 */
@Service
public class EstadoDelBot implements PausaDelBot {

    private static final Logger log = LoggerFactory.getLogger(EstadoDelBot.class);

    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    /** Sin la integración con el bot nuevo no hay implementación: todo número es LEGADO. */
    private final ObjectProvider<RutaDeSalida> ruta;

    public EstadoDelBot(JdbcClient jdbc, AuditoriaService auditoria, Clock reloj, ObjectProvider<RutaDeSalida> ruta) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.ruta = ruta;
    }

    /** @param cambiadoPor {@code null} si nunca se tocó */
    public record Estado(boolean activo, String cambiadoPor, Instant cambiadoEn) {
    }

    public Estado estado() {
        return jdbc.sql("select activo, cambiado_por, cambiado_en from crm.bot_estado where id = 1")
                .query((rs, n) -> new Estado(rs.getBoolean("activo"), rs.getString("cambiado_por"),
                        rs.getTimestamp("cambiado_en").toInstant()))
                .optional()
                .orElse(new Estado(true, null, null));
    }

    @Override
    public boolean enPausa() {
        return !estado().activo() || atiendeElBotNuevo();
    }

    /** El número está en fase NUEVO: contesta el servicio de conversación, no este bot. */
    public boolean atiendeElBotNuevo() {
        RutaDeSalida actual = ruta.getIfAvailable();
        return actual != null && actual.fase() == RutaDeSalida.Fase.NUEVO;
    }

    /** @param staffUsuario quien lo cambia desde la consola; va a la auditoría */
    @Transactional
    public Estado cambiar(boolean activo, String staffUsuario) {
        if (staffUsuario == null || staffUsuario.isBlank()) {
            throw new IllegalArgumentException("Falta quién cambia el estado del bot (staffUsuario)");
        }
        String quien = staffUsuario.strip();
        Timestamp ahora = Timestamp.from(reloj.instant());
        int cambiadas = jdbc.sql("update crm.bot_estado set activo = ?, cambiado_por = ?, cambiado_en = ? where id = 1")
                .params(activo, quien, ahora)
                .update();
        if (cambiadas == 0) {
            jdbc.sql("insert into crm.bot_estado (id, activo, cambiado_por, cambiado_en) values (1, ?, ?, ?)")
                    .params(activo, quien, ahora)
                    .update();
        }
        auditoria.registrar("consola:" + quien, activo ? Acciones.BOT_REANUDADO : Acciones.BOT_PAUSADO,
                "BOT", null, null, null);
        log.info("bot.{} por={}", activo ? "reanudado" : "pausado", quien);
        return estado();
    }
}
