package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Qué avisos nacen al agendar y cuándo salen (FR-21 a FR-23): la confirmación, la preparación (si la agenda tiene texto), el recordatorio
 * largo y el corto. Uno cuyo momento ya pasó nace {@code CANCELADO} con motivo {@code no_aplica}. El de reagendar no nace aquí: sale al marcar
 * «No asistió» o al cancelar con aviso.
 */
public final class PlanDeAvisos {

    public static final String NO_APLICA = "no_aplica";

    /** Un aviso por crear: {@code estado} es {@code PENDIENTE} o {@code CANCELADO} (con su motivo). */
    public record Previsto(TipoDeAviso tipo, Instant enviarEn, AvisoDeCita.Estado estado, String motivo) {
    }

    private PlanDeAvisos() {
    }

    public static List<Previsto> de(Agenda agenda, Instant inicio, Instant ahora) {
        List<Previsto> plan = new ArrayList<>();
        plan.add(new Previsto(TipoDeAviso.CONFIRMACION, ahora, AvisoDeCita.Estado.PENDIENTE, null));
        if (agenda.textoPreparacion() != null && !agenda.textoPreparacion().isBlank()) {
            if (agenda.preparacionMinAntes() == null) {
                plan.add(new Previsto(TipoDeAviso.PREPARACION, ahora, AvisoDeCita.Estado.PENDIENTE, null));
            } else {
                plan.add(conMomento(TipoDeAviso.PREPARACION, inicio.minus(Duration.ofMinutes(agenda.preparacionMinAntes())), ahora));
            }
        }
        plan.add(conMomento(TipoDeAviso.RECORDATORIO_LARGO, inicio.minus(Duration.ofMinutes(agenda.avisoLargoMin())), ahora));
        plan.add(conMomento(TipoDeAviso.RECORDATORIO_CORTO, inicio.minus(Duration.ofMinutes(agenda.avisoCortoMin())), ahora));
        return plan;
    }

    private static Previsto conMomento(TipoDeAviso tipo, Instant momento, Instant ahora) {
        return momento.isAfter(ahora) ? new Previsto(tipo, momento, AvisoDeCita.Estado.PENDIENTE, null)
                : new Previsto(tipo, momento, AvisoDeCita.Estado.CANCELADO, NO_APLICA);
    }
}
