package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;

/**
 * Las columnas del pipeline de oportunidades, y cómo se llega a cada una sin que nadie teclee
 * nada (salvo {@link #CITA}, {@link #CLIENTE} y «Perdido», que marca una persona): se derivan del interés, del estado del asistente y de la supresión.
 *
 * <p>Una oportunidad es una persona (un teléfono) en un evento. Quien está en dos eventos tiene
 * dos oportunidades, y cada una avanza por su cuenta.
 */
public enum EtapaOportunidad {
    /** Escribió por el evento (interés frío) y todavía no dio otra señal. */
    NUEVO("Nuevo"),
    /** Eligió el evento, empezó a inscribirse o dio su nombre (tibio o caliente). */
    INTERESADO("Interesado"),
    INSCRITO("Inscrito"),
    CONFIRMADO("Confirmado"),
    /** Asistió (o asistió y respondió la encuesta). */
    ASISTIO("Asistió"),
    /** Tiene una cita agendada con el equipo. La marca una persona (R1, spec 037). */
    CITA("Cita"),
    /** Ya compró. La marca una persona (R1, spec 037). */
    CLIENTE("Cliente"),
    /** Pidió la baja, canceló, no vino, o el equipo la dio por perdida a mano. */
    PERDIDO("Perdido");

    /** Por qué una oportunidad está en «Perdido». */
    public enum Motivo { BAJA, CANCELADO, NO_SHOW, A_MANO }

    /** La etapa y, si es «Perdido», por qué. */
    public record Derivada(EtapaOportunidad etapa, Motivo motivo) {
    }

    private final String etiqueta;

    EtapaOportunidad(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String etiqueta() {
        return etiqueta;
    }

    /**
     * La etapa de una persona en un evento.
     *
     * <p>El orden de las reglas es la decisión:
     * <ol>
     *   <li>Lo que el equipo marcó a mano manda: si lo dio por perdido, está perdido.</li>
     *   <li>La baja (del asistente o por teléfono, en {@code supresion_global}) gana a todo: a esa
     *       persona no se le puede volver a escribir, así que no es una oportunidad viva.</li>
     *   <li>Con asistente, su estado; sin él, la temperatura del interés.</li>
     * </ol>
     *
     * @param estado          estado del asistente en ese evento, o {@code null} si no se inscribió
     * @param temperatura     la del interés en ese evento, o {@code null} si no hay fila
     * @param suprimido       el teléfono está en {@code supresion_global}
     * @param perdidoAMano    el equipo la marcó como perdida en ese evento
     */
    public static Derivada derivar(Estado estado, Temperatura temperatura, boolean suprimido,
                                   boolean perdidoAMano) {
        return derivar(estado, temperatura, suprimido, perdidoAMano, null);
    }

    /**
     * Igual que {@link #derivar(Estado, Temperatura, boolean, boolean)}, con la marca que una
     * persona puso a mano: {@link #CITA} o {@link #CLIENTE}. La baja sigue ganando a todo; la
     * marca gana a lo calculado. Con {@code null} (o cualquier otra etapa) manda lo calculado.
     */
    public static Derivada derivar(Estado estado, Temperatura temperatura, boolean suprimido,
                                   boolean perdidoAMano, EtapaOportunidad marcaManual) {
        if (perdidoAMano) {
            return new Derivada(PERDIDO, Motivo.A_MANO);
        }
        if (suprimido || estado == Estado.BAJA) {
            return new Derivada(PERDIDO, Motivo.BAJA);
        }
        if (marcaManual == CITA || marcaManual == CLIENTE) {
            return new Derivada(marcaManual, null);
        }
        if (estado != null) {
            return switch (estado) {
                case CANCELADO -> new Derivada(PERDIDO, Motivo.CANCELADO);
                case NO_SHOW -> new Derivada(PERDIDO, Motivo.NO_SHOW);
                case ASISTIO, RESPONDIO -> new Derivada(ASISTIO, null);
                case CONFIRMADO -> new Derivada(CONFIRMADO, null);
                case REGISTRADO -> new Derivada(INSCRITO, null);
                case BAJA -> new Derivada(PERDIDO, Motivo.BAJA);
            };
        }
        if (temperatura == Temperatura.TIBIO || temperatura == Temperatura.CALIENTE) {
            return new Derivada(INTERESADO, null);
        }
        return new Derivada(NUEVO, null);
    }

    /** «Por qué se perdió», dicho como lo diría el equipo. */
    public static String motivoLegible(Motivo motivo) {
        if (motivo == null) {
            return null;
        }
        return switch (motivo) {
            case BAJA -> "Pidió la baja";
            case CANCELADO -> "Canceló";
            case NO_SHOW -> "No vino";
            case A_MANO -> "Marcado a mano";
        };
    }
}
