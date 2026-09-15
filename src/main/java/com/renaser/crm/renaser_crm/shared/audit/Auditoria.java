package com.renaser.crm.renaser_crm.shared.audit;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Rastro append-only. Tabla de P2; <b>todos</b> escriben aquí a través de
 * {@link AuditoriaService}. Nunca se actualiza ni se borra una fila.
 */
@Entity
@Table(name = "auditoria")
public class Auditoria extends EntidadBase {

    @Column(name = "ocurrido_en", nullable = false)
    private Instant ocurridoEn;

    @Column(nullable = false)
    private String actor;

    @Column(nullable = false)
    private String accion;

    private String entidad;

    @Column(name = "entidad_id")
    private UUID entidadId;

    /** Clave de negocio por la que se cuenta (el teléfono, en los envíos). */
    private String clave;

    private String motivo;

    private String detalle;

    protected Auditoria() {
    }

    Auditoria(UUID id, Instant ocurridoEn, String actor, String accion, String entidad,
              UUID entidadId, String clave, String motivo, String detalle) {
        super(id);
        this.ocurridoEn = ocurridoEn;
        this.actor = actor;
        this.accion = accion;
        this.entidad = entidad;
        this.entidadId = entidadId;
        this.clave = clave;
        this.motivo = motivo;
        this.detalle = detalle;
    }

    public Instant getOcurridoEn() {
        return ocurridoEn;
    }

    public String getActor() {
        return actor;
    }

    public String getAccion() {
        return accion;
    }

    public String getEntidad() {
        return entidad;
    }

    public UUID getEntidadId() {
        return entidadId;
    }

    public String getClave() {
        return clave;
    }

    public String getMotivo() {
        return motivo;
    }

    public String getDetalle() {
        return detalle;
    }
}
