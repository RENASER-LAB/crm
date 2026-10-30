package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.dto.Estado;

/**
 * <b>PROPUESTA P1</b> — el mínimo que P1 necesita de P2 para poder mandar un mensaje.
 *
 * <p>Deliberadamente pequeño: nada de historial, ni de otras personas, ni de PII que el canal
 * no use.
 */
public record MessagingContext(
        UUID asistenteId,
        String nombre,
        String telefonoE164,
        Evento evento,
        List<Dia> dias,
        Inscripcion inscripcion,
        boolean mensajesAceptados,
        UUID cuentaWhatsapp) {

    /**
     * Sin cuenta: la forma de antes de la spec 025. {@code cuentaWhatsapp} es la cuenta del bot (el número de WhatsApp)
     * por la que se inscribió la persona o, si no, la del primer número de su evento; {@code null} = el principal de
     * siempre.
     */
    public MessagingContext(UUID asistenteId, String nombre, String telefonoE164, Evento evento, List<Dia> dias,
                            Inscripcion inscripcion, boolean mensajesAceptados) {
        this(asistenteId, nombre, telefonoE164, evento, dias, inscripcion, mensajesAceptados, null);
    }

    /**
     * Con consentimiento: la forma de siempre. {@code mensajesAceptados} falso es quien se inscribió «sin recibir
     * mensajes» (specs/021): la agenda no le programa nada proactivo.
     */
    public MessagingContext(UUID asistenteId, String nombre, String telefonoE164, Evento evento, List<Dia> dias,
                            Inscripcion inscripcion) {
        this(asistenteId, nombre, telefonoE164, evento, dias, inscripcion, true);
    }

    public record Evento(UUID id, String slug, String nombre, String sede) {
    }

    /**
     * @param lugar dónde es ese día, ya resuelto (el del día o, si no tiene, el del evento);
     *              {@code null} si quien arma el contexto no lo sabe
     */
    public record Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, Lugar lugar) {

        /** Sin lugar: la forma de antes de V18. */
        public Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
            this(id, fecha, inicio, fin, null);
        }
    }

    /** @param diasConfirmados los días que confirmó por separado (botón «Confirmo» de su entrada de ese día) */
    public record Inscripcion(Estado estado, List<UUID> dias, List<UUID> diasConfirmados) {

        public Inscripcion {
            diasConfirmados = diasConfirmados == null ? List.of() : List.copyOf(diasConfirmados);
        }

        /** Sin confirmaciones por día: la forma de antes de V47. */
        public Inscripcion(Estado estado, List<UUID> dias) {
            this(estado, dias, List.of());
        }
    }
}
