package com.renaser.crm.renaser_crm.campanas.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * De qué campaña y variante vino un asistente. Una fila por (asistente, campaña, variante); la
 * primera manda y las demás son toques. Nunca impide un registro: si la variante estaba
 * archivada, se registra igual y queda marcado.
 */
@Entity
@Table(name = "campana_atribucion")
public class Atribucion extends EntidadBase {

    public enum Canal { LANDING, WHATSAPP }

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    @Column(name = "campana_id", nullable = false)
    private UUID campanaId;

    @Column(name = "variante_id")
    private UUID varianteId;

    @Column(name = "version_numero")
    private Integer versionNumero;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Canal canal;

    @Column(nullable = false)
    private boolean primera;

    @Column(name = "desde_archivada", nullable = false)
    private boolean desdeArchivada;

    /** JSON con utm_source, utm_campaign, utm_content y ctwa_clid. */
    @Column(nullable = false)
    private String utm;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    protected Atribucion() {
    }

    public Atribucion(UUID id, UUID asistenteId, UUID campanaId, UUID varianteId, Integer versionNumero,
                      Canal canal, boolean primera, boolean desdeArchivada, String utm, Instant creadoEn) {
        super(id);
        this.asistenteId = asistenteId;
        this.campanaId = campanaId;
        this.varianteId = varianteId;
        this.versionNumero = versionNumero;
        this.canal = canal;
        this.primera = primera;
        this.desdeArchivada = desdeArchivada;
        this.utm = utm;
        this.creadoEn = creadoEn;
    }

    public UUID getAsistenteId() { return asistenteId; }
    public UUID getCampanaId() { return campanaId; }
    public UUID getVarianteId() { return varianteId; }
    public Integer getVersionNumero() { return versionNumero; }
    public Canal getCanal() { return canal; }
    public boolean isPrimera() { return primera; }
    public boolean isDesdeArchivada() { return desdeArchivada; }
    public String getUtm() { return utm; }
    public Instant getCreadoEn() { return creadoEn; }
}
