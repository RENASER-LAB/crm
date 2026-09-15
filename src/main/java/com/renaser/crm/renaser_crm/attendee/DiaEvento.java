package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

/** Un día concreto de un evento. {@code inicio} y {@code fin} son hora local del evento. */
@Entity
@Table(name = "dia_evento")
public class DiaEvento extends EntidadBase {

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(nullable = false)
    private LocalTime inicio;

    @Column(nullable = false)
    private LocalTime fin;

    protected DiaEvento() {
    }

    public DiaEvento(UUID id, UUID eventoId, LocalDate fecha, LocalTime inicio, LocalTime fin) {
        super(id);
        this.eventoId = eventoId;
        this.fecha = fecha;
        this.inicio = inicio;
        this.fin = fin;
    }

    public void ajustarHorario(LocalTime inicio, LocalTime fin) {
        this.inicio = inicio;
        this.fin = fin;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    public LocalDate getFecha() {
        return fecha;
    }

    public LocalTime getInicio() {
        return inicio;
    }

    public LocalTime getFin() {
        return fin;
    }

    public Instant inicioEn(ZoneId zona) {
        return fecha.atTime(inicio).atZone(zona).toInstant();
    }

    /** Fin del día: es el {@code exp} del ticket de ese día. */
    public Instant finEn(ZoneId zona) {
        return fecha.atTime(fin).atZone(zona).toInstant();
    }
}
