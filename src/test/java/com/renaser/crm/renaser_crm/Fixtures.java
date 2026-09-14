package com.renaser.crm.renaser_crm;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.events.EstadoAsistente;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/** Datos de prueba compartidos. Un solo sitio para no repetir constructores largos. */
public final class Fixtures {

    public static final UUID ASISTENTE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    public static final UUID EVENTO = UUID.fromString("22222222-2222-2222-2222-222222222222");
    public static final UUID DIA = UUID.fromString("33333333-3333-3333-3333-333333333333");
    public static final String TELEFONO = "+51987654321";
    public static final String SLUG = "congreso-ia-2026";

    private Fixtures() {
    }

    /** Offsets iguales a los del ejemplo de {@code contracts/vault-schema.md}. */
    public static EventConfig eventConfig() {
        return eventConfig(LocalDate.of(2026, 10, 20), LocalTime.of(9, 0), LocalTime.of(18, 0));
    }

    public static EventConfig eventConfig(LocalDate fecha, LocalTime inicio, LocalTime fin) {
        return new EventConfig(
                SLUG, "Congreso IA Lima", "Centro de Convenciones", -12.09, -77.03,
                List.of(new EventConfig.DiaEvento(DIA, fecha, inicio, fin)),
                15,
                List.of(120, 60),
                30,
                60,
                4,
                new EventConfig.Plantillas("confirmacion_registro", "recordatorio_evento",
                        "ubicacion_evento", "qr_acceso", "encuesta_post_evento"));
    }

    public static MessagingContext contexto() {
        return contexto(EstadoAsistente.REGISTRADO);
    }

    public static MessagingContext contexto(EstadoAsistente estado) {
        EventConfig config = eventConfig();
        EventConfig.DiaEvento dia = config.dias().get(0);
        return new MessagingContext(
                ASISTENTE, "María", TELEFONO,
                new MessagingContext.Evento(EVENTO, SLUG, config.nombre(), config.sede()),
                List.of(new MessagingContext.Dia(dia.id(), dia.fecha(), dia.inicio(), dia.fin())),
                new MessagingContext.Inscripcion(estado, List.of(DIA)));
    }
}
