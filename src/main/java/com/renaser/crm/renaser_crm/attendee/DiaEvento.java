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
import org.hibernate.annotations.JdbcType;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;

/** Un día concreto de un evento. {@code inicio} y {@code fin} son hora local del evento. */
@Entity
@Table(name = "dia_evento")
public class DiaEvento extends EntidadBase {

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Column(nullable = false)
    private LocalDate fecha;

    /**
     * Hora de pared, sin zona: {@code LocalTimeJdbcType} la manda tal cual. Con el tipo por
     * defecto, {@code hibernate.jdbc.time_zone=UTC} la corría cinco horas al guardar y al leer;
     * dentro de la app cuadraba, pero un día cargado por SQL salía con la hora equivocada.
     */
    @Column(nullable = false)
    @JdbcType(LocalTimeJdbcType.class)
    private LocalTime inicio;

    @Column(nullable = false)
    @JdbcType(LocalTimeJdbcType.class)
    private LocalTime fin;

    /**
     * Lugar propio del día (V18). Todo nullable: un día sin sede ni dirección usa las del evento
     * ({@link LugarDeDia}).
     */
    private String sede;

    private String direccion;

    @Column(name = "maps_url")
    private String mapsUrl;

    private Double lat;

    private Double lng;

    /**
     * Enlace de la sesión en línea (V69, spec 039). Es del día, como la sede: quien cambia el enlace desde una
     * campaña lo cambia para todas las que comparten el día. No cuenta como lugar propio.
     */
    @Column(name = "enlace_virtual")
    private String enlaceVirtual;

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

    /** Solo para días sin inscritos: lo decide {@code GestionEventos}. */
    public void reprogramar(LocalDate fecha, LocalTime inicio, LocalTime fin) {
        this.fecha = fecha;
        ajustarHorario(inicio, fin);
    }

    public void cambiarLugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
        this.sede = sede;
        this.direccion = direccion;
        this.mapsUrl = mapsUrl;
        this.lat = lat;
        this.lng = lng;
    }

    public void cambiarEnlaceVirtual(String enlaceVirtual) {
        this.enlaceVirtual = enlaceVirtual;
    }

    /** Sede o dirección propias: si no, el día es en el lugar del evento. */
    public boolean tieneLugarPropio() {
        return (sede != null && !sede.isBlank()) || (direccion != null && !direccion.isBlank());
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

    public String getSede() {
        return sede;
    }

    public String getDireccion() {
        return direccion;
    }

    public String getMapsUrl() {
        return mapsUrl;
    }

    public String getEnlaceVirtual() {
        return enlaceVirtual;
    }

    public Double getLat() {
        return lat;
    }

    public Double getLng() {
        return lng;
    }

    public Instant inicioEn(ZoneId zona) {
        return fecha.atTime(inicio).atZone(zona).toInstant();
    }

    /** Fin del día: es el {@code exp} del ticket de ese día. */
    public Instant finEn(ZoneId zona) {
        return fecha.atTime(fin).atZone(zona).toInstant();
    }
}
