package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * Los horarios libres de una agenda (FR-16): cada {@code duracion} minutos dentro de cada tramo semanal, en la zona de la agenda, menos lo que
 * toca un bloqueo o una cita agendada, lo que queda antes de la anticipación mínima y lo que cae más allá de los días que se ofrecen.
 * Pura: <b>no tiene reloj propio</b>, recibe {@code ahora}.
 */
public final class GrillaDeHorarios {

    /** Un rango ocupado: un bloqueo, una cita o lo que Google Calendar dice que está ocupado. */
    public record Intervalo(Instant desde, Instant hasta) {
        boolean toca(Instant inicio, Instant fin) {
            return inicio.isBefore(hasta) && fin.isAfter(desde);
        }
    }

    private GrillaDeHorarios() {
    }

    /**
     * @param ocupados citas agendadas y ocupados externos; un horario que los toca no está libre
     * @return los inicios libres, ordenados y sin repetir
     */
    public static NavigableSet<Instant> libres(ZoneId zona, int duracionMin, int anticipacionHoras, int diasAdelante, List<Tramo> tramos,
                                               List<Intervalo> bloqueos, List<Intervalo> ocupados, Instant ahora) {
        NavigableSet<Instant> libres = new TreeSet<>();
        Instant primero = ahora.plus(Duration.ofHours(anticipacionHoras));
        Instant limite = ahora.plus(Duration.ofDays(diasAdelante));
        Duration duracion = Duration.ofMinutes(duracionMin);
        LocalDate dia = ahora.atZone(zona).toLocalDate();
        LocalDate ultimo = limite.atZone(zona).toLocalDate();
        for (; !dia.isAfter(ultimo); dia = dia.plusDays(1)) {
            int semana = dia.getDayOfWeek().getValue();
            for (Tramo t : tramos) {
                if (t.diaSemana() != semana) continue;
                for (LocalTime hora = t.desde(); !hora.plus(duracion).isAfter(t.hasta()) && !hora.plus(duracion).isBefore(hora);
                     hora = hora.plus(duracion)) {
                    Instant inicio = dia.atTime(hora).atZone(zona).toInstant();
                    Instant fin = inicio.plus(duracion);
                    if (inicio.isBefore(primero) || !inicio.isBefore(limite)) continue;
                    if (bloqueos.stream().anyMatch(b -> b.toca(inicio, fin)) || ocupados.stream().anyMatch(o -> o.toca(inicio, fin))) continue;
                    libres.add(inicio);
                }
            }
        }
        return libres;
    }

    /** ¿Es {@code inicio} un horario de la grilla, ignorando lo ocupado? Sirve para decir «ocupado» o «no existe». */
    public static boolean enLaGrilla(ZoneId zona, int duracionMin, int anticipacionHoras, int diasAdelante, List<Tramo> tramos,
                                     List<Intervalo> bloqueos, Instant inicio, Instant ahora) {
        return libres(zona, duracionMin, anticipacionHoras, diasAdelante, tramos, bloqueos, List.of(), ahora).contains(inicio);
    }
}
