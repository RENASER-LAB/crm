package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

/** Evento. Su configuración operativa vive en {@code vault/eventos/<slug>.md}. */
@Entity
@Table(name = "evento")
public class Evento extends EntidadBase {

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(nullable = false)
    private String nombre;

    private String sede;

    private Double lat;

    private Double lng;

    @Column(name = "cierre_registro_min", nullable = false)
    private int cierreRegistroMin;

    @Column(name = "tope_mensajes_dia", nullable = false)
    private int topeMensajesDia;

    @Column(name = "zona_horaria", nullable = false)
    private String zonaHoraria;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    protected Evento() {
    }

    public Evento(UUID id, String slug, String nombre, String sede, Double lat, Double lng,
                  int cierreRegistroMin, int topeMensajesDia, String zonaHoraria, Instant creadoEn) {
        super(id);
        this.slug = slug;
        this.nombre = nombre;
        this.sede = sede;
        this.lat = lat;
        this.lng = lng;
        this.cierreRegistroMin = cierreRegistroMin;
        this.topeMensajesDia = topeMensajesDia;
        this.zonaHoraria = zonaHoraria;
        this.creadoEn = creadoEn;
    }

    public void actualizarDesdeVault(String nombre, String sede, Double lat, Double lng,
                                     int cierreRegistroMin, int topeMensajesDia) {
        this.nombre = nombre;
        this.sede = sede;
        this.lat = lat;
        this.lng = lng;
        this.cierreRegistroMin = cierreRegistroMin;
        this.topeMensajesDia = topeMensajesDia;
    }

    public String getSlug() {
        return slug;
    }

    public String getNombre() {
        return nombre;
    }

    public String getSede() {
        return sede;
    }

    public Double getLat() {
        return lat;
    }

    public Double getLng() {
        return lng;
    }

    public int getCierreRegistroMin() {
        return cierreRegistroMin;
    }

    public int getTopeMensajesDia() {
        return topeMensajesDia;
    }

    public ZoneId getZona() {
        return ZoneId.of(zonaHoraria);
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }
}
