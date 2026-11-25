package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * El Google Calendar del responsable de una agenda (spec 040, C7): opcional por agenda y <b>apagado</b> hasta que el servidor tenga las credenciales
 * de Google ({@code renaser.google.*}). La agenda propia sigue siendo la base: con Google conectado, la disponibilidad descuenta lo ocupado del
 * calendario y agendar, reagendar o cancelar crean, mueven o borran el evento. Un fallo de Google nunca impide agendar.
 *
 * <p>Los implementan {@code CalendarioFalso} (pruebas), {@code GoogleCalendarHttp} (real, sin SDK) y {@code CalendarioApagado}.
 */
public interface CalendarioDeResponsable {

    /** ¿Hay credenciales de Google en el servidor? Sin ellas nadie puede conectar un calendario. */
    boolean configurado();

    /** La dirección de Google donde el responsable da su permiso; {@code estado} vuelve intacto en la devolución. */
    String urlDeConexion(String estado);

    /** Cambia el código de la devolución por el permiso duradero y dice de quién es el calendario. */
    Conexion completar(String codigo);

    /** @param refresco el permiso duradero, en claro: se guarda cifrado y nunca sale por la API */
    record Conexion(String refresco, String calendarioId) {
    }

    List<Intervalo> ocupados(String refresco, String calendarioId, Instant desde, Instant hasta);

    /** @return el id del evento creado */
    String crearEvento(String refresco, String calendarioId, Evento evento);

    void moverEvento(String refresco, String calendarioId, String eventoId, Evento evento);

    void borrarEvento(String refresco, String calendarioId, String eventoId);

    /** Lo que se crea en el calendario del responsable. */
    record Evento(UUID citaId, String titulo, String descripcion, Instant inicio, Instant fin, String zona, String enlace) {
    }

    /** Google no respondió o rechazó la llamada. Nunca lleva un permiso en su mensaje. */
    class NoDisponible extends RuntimeException {
        public NoDisponible(String mensaje) {
            super(mensaje);
        }
    }
}
