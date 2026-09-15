package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Un hilo por teléfono. {@code asistenteId} es de P2: se copia, no se referencia. */
@Entity
@Table(name = "conversacion")
public class ConversacionEntity {

    @Id
    private UUID id;

    @Column(name = "telefono_normalizado", nullable = false, unique = true)
    private String telefonoNormalizado;

    @Column(name = "numero_whatsapp_id")
    private UUID numeroWhatsappId;

    @Column(name = "asistente_id")
    private UUID asistenteId;

    @Column(name = "ultimo_entrante_en")
    private Instant ultimoEntranteEn;

    @Column(name = "ultimo_saliente_en")
    private Instant ultimoSalienteEn;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn = Instant.now();

    protected ConversacionEntity() {
    }

    public ConversacionEntity(UUID id, String telefonoNormalizado) {
        this.id = id;
        this.telefonoNormalizado = telefonoNormalizado;
    }

    public UUID getId() {
        return id;
    }

    public String getTelefonoNormalizado() {
        return telefonoNormalizado;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public void setAsistenteId(UUID asistenteId) {
        this.asistenteId = asistenteId;
    }

    public UUID getNumeroWhatsappId() {
        return numeroWhatsappId;
    }

    public void setNumeroWhatsappId(UUID numeroWhatsappId) {
        this.numeroWhatsappId = numeroWhatsappId;
    }

    public Instant getUltimoEntranteEn() {
        return ultimoEntranteEn;
    }

    public void marcarEntrante(Instant cuando) {
        this.ultimoEntranteEn = cuando;
        this.actualizadoEn = Instant.now();
    }

    public Instant getUltimoSalienteEn() {
        return ultimoSalienteEn;
    }

    public void marcarSaliente(Instant cuando) {
        this.ultimoSalienteEn = cuando;
        this.actualizadoEn = Instant.now();
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }
}
