package com.renaser.crm.renaser_crm;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.DiaConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;

/** Datos de prueba compartidos. Un solo sitio para no repetir constructores largos. */
public final class Fixtures {

    public static final UUID ASISTENTE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    public static final UUID EVENTO = UUID.fromString("22222222-2222-2222-2222-222222222222");
    public static final UUID DIA = UUID.fromString("33333333-3333-3333-3333-333333333333");
    public static final String TELEFONO = "+51987654321";
    public static final String SLUG = "congreso-ia-2026";
    public static final LocalDate FECHA = LocalDate.of(2026, 10, 20);
    public static final LocalTime INICIO = LocalTime.of(9, 0);
    public static final LocalTime FIN = LocalTime.of(18, 0);

    private Fixtures() {
    }

    /** Offsets iguales a los del ejemplo de {@code contracts/vault-schema.md}. */
    public static EventConfig eventConfig() {
        return eventConfig(List.of(120, 60), 30, 60);
    }

    public static EventConfig eventConfig(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin) {
        return new EventConfig(
                SLUG, "Congreso IA Lima", "Centro de Convenciones", -12.09, -77.03,
                List.of(new DiaConfig(FECHA, INICIO, FIN)),
                recordatoriosMin, qrMin, encuestaPostMin, 4, 15,
                PlantillasEvento.porDefecto());
    }

    public static MessagingContext contexto() {
        return contexto(Estado.REGISTRADO);
    }

    /**
     * El día lleva el id real de P2: es de donde el scheduler lo toma, porque el vault no
     * declara ids.
     */
    public static MessagingContext contexto(Estado estado) {
        return new MessagingContext(
                ASISTENTE, "María", TELEFONO,
                new MessagingContext.Evento(EVENTO, SLUG, "Congreso IA Lima", "Centro de Convenciones"),
                List.of(new MessagingContext.Dia(DIA, FECHA, INICIO, FIN)),
                new MessagingContext.Inscripcion(estado, List.of(DIA)));
    }
}
