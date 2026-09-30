package com.renaser.crm.renaser_crm.campanas.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Una pasada del revisor sobre una versión. Vale la última de cada versión. */
@Entity
@Table(name = "campana_revision")
public class Revision extends EntidadBase {

    public enum Estado {
        EN_CURSO,
        SIN_HALLAZGOS,
        CON_HALLAZGOS,
        NO_DISPONIBLE
    }

    @Column(name = "version_id", nullable = false)
    private UUID versionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "huella_evento", nullable = false)
    private String huellaEvento;

    @Column(nullable = false)
    private String motor;

    @Column(name = "mapeo_propuesto")
    private String mapeoPropuesto;

    private String error;

    @Column(name = "iniciada_en", nullable = false)
    private Instant iniciadaEn;

    @Column(name = "terminada_en")
    private Instant terminadaEn;

    protected Revision() {
    }

    public Revision(UUID id, UUID versionId, String huellaEvento, Instant ahora) {
        super(id);
        this.versionId = versionId;
        this.estado = Estado.EN_CURSO;
        this.huellaEvento = huellaEvento;
        this.motor = "DETERMINISTA";
        this.iniciadaEn = ahora;
    }

    public void terminar(Estado estado, String motor, String mapeoPropuesto, String error, Instant ahora) {
        this.estado = estado;
        this.motor = motor;
        this.mapeoPropuesto = mapeoPropuesto;
        this.error = error;
        this.terminadaEn = ahora;
    }

    public UUID getVersionId() { return versionId; }
    public Estado getEstado() { return estado; }
    public String getHuellaEvento() { return huellaEvento; }
    public String getMotor() { return motor; }
    public String getMapeoPropuesto() { return mapeoPropuesto; }
    public String getError() { return error; }
    public Instant getIniciadaEn() { return iniciadaEn; }
    public Instant getTerminadaEn() { return terminadaEn; }
}
