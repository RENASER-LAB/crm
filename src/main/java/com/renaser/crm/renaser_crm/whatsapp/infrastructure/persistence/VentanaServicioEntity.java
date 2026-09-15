package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Ventana de servicio de la conversación.
 *
 * <p>{@code SERVICIO} = 24 h desde el último entrante. {@code FEP_72H} = apertura gratuita de
 * 72 h por Click-to-WhatsApp. Una fila por conversación: la ventana es un estado, no un log.
 */
@Entity
@Table(name = "ventana_servicio")
public class VentanaServicioEntity {

    public static final String SERVICIO = "SERVICIO";
    public static final String FEP_72H = "FEP_72H";

    @Id
    private UUID id;

    @Column(name = "conversacion_id", nullable = false, unique = true)
    private UUID conversacionId;

    @Column(name = "abierta_en", nullable = false)
    private Instant abiertaEn = Instant.now();

    /** V1 la llama expira_en. Es el fin de la ventana de servicio. */
    @Column(name = "expira_en", nullable = false)
    private Instant abiertaHasta;

    @Column(name = "tipo_apertura", nullable = false)
    private String tipoApertura = SERVICIO;

    @Column(name = "actualizado_en")
    private Instant actualizadoEn = Instant.now();

    protected VentanaServicioEntity() {
    }

    public VentanaServicioEntity(UUID id, UUID conversacionId, Instant abiertaHasta, String tipoApertura) {
        this.id = id;
        this.conversacionId = conversacionId;
        this.abiertaHasta = abiertaHasta;
        this.tipoApertura = tipoApertura;
    }

    public UUID getId() {
        return id;
    }

    public UUID getConversacionId() {
        return conversacionId;
    }

    public Instant getAbiertaHasta() {
        return abiertaHasta;
    }

    public String getTipoApertura() {
        return tipoApertura;
    }

    /** La ventana sólo se extiende, nunca se acorta: un entrante nuevo no puede cerrar una FEP. */
    public void extenderHasta(Instant nueva, String tipo) {
        if (nueva.isAfter(this.abiertaHasta)) {
            this.abiertaHasta = nueva;
            this.tipoApertura = tipo;
        }
        this.actualizadoEn = Instant.now();
    }

    public boolean abiertaEn(Instant momento) {
        return abiertaHasta.isAfter(momento);
    }
}
