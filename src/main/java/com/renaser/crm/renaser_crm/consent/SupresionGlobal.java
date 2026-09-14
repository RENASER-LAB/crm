package com.renaser.crm.renaser_crm.consent;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Lista de no-contactar. <b>La clave es el teléfono</b>, no el asistente: por eso una baja
 * sobrevive a un registro nuevo, en este evento o en cualquier otro.
 */
@Entity
@Table(name = "supresion_global")
public class SupresionGlobal extends EntidadBase {

    @Column(name = "telefono_normalizado", nullable = false, unique = true)
    private String telefonoNormalizado;

    private String motivo;

    private String origen;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    protected SupresionGlobal() {
    }

    public SupresionGlobal(String telefonoNormalizado, String motivo, String origen,
                           Instant creadoEn) {
        super(UUID.randomUUID());
        this.telefonoNormalizado = telefonoNormalizado;
        this.motivo = motivo;
        this.origen = origen;
        this.creadoEn = creadoEn;
    }

    public String getTelefonoNormalizado() {
        return telefonoNormalizado;
    }

    public String getMotivo() {
        return motivo;
    }

    public String getOrigen() {
        return origen;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }
}
