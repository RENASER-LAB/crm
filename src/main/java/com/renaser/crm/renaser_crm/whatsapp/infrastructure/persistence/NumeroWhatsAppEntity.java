package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * El número emisor y su límite diario.
 *
 * <p>El tier es la restricción que muerde el día del evento: un número nuevo alcanza 250
 * destinatarios únicos cada 24 h. Se modela para que el gate pueda DIFERIR en vez de perder
 * mensajes en silencio.
 */
@Entity
@Table(name = "numero_whatsapp")
public class NumeroWhatsAppEntity {

    @Id
    private UUID id;

    @Column(name = "phone_number_id", nullable = false, unique = true)
    private String phoneNumberId;

    @Column(name = "display_number")
    private String displayNumber;

    @Column(name = "quality_rating", nullable = false)
    private String qualityRating = "VERDE";

    @Column(name = "tier", nullable = false)
    private int tier = 250;

    @Column(name = "destinatarios_hoy", nullable = false)
    private int destinatariosHoy;

    @Column(name = "dia_contador", nullable = false)
    private LocalDate diaContador = LocalDate.now();

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn = Instant.now();

    protected NumeroWhatsAppEntity() {
    }

    public NumeroWhatsAppEntity(UUID id, String phoneNumberId, int tier) {
        this.id = id;
        this.phoneNumberId = phoneNumberId;
        this.tier = tier;
    }

    public UUID getId() {
        return id;
    }

    public String getPhoneNumberId() {
        return phoneNumberId;
    }

    public int getTier() {
        return tier;
    }

    public String getQualityRating() {
        return qualityRating;
    }

    public int getDestinatariosHoy() {
        return destinatariosHoy;
    }

    public void registrarCalidad(String qualityRating, int tier) {
        this.qualityRating = qualityRating;
        this.tier = tier;
        this.actualizadoEn = Instant.now();
    }
}
