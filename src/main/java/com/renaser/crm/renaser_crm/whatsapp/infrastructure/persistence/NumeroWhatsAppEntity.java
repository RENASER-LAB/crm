package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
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
 *
 * <p><b>Dos campos, no uno.</b> Meta expresa el tier como etiqueta ({@code TIER_250},
 * {@code TIER_1K}, {@code UNLIMITED}) y eso es lo que guarda {@code tier}; el número de
 * destinatarios que esa etiqueta permite va en {@code limite_diario}, que es con lo que se
 * compara. Mezclarlos obligaría a traducir la etiqueta en cada consulta.
 */
@Entity
@Table(name = "numero_whatsapp")
public class NumeroWhatsAppEntity {

    @Id
    private UUID id;

    @Column(name = "phone_number_id", nullable = false, unique = true)
    private String phoneNumberId;

    /** El número tal y como lo ve una persona, sólo para el log y la consola. */
    @Column(name = "display")
    private String display;

    /** Etiqueta de Meta: {@code TIER_250}, {@code TIER_1K}, {@code TIER_10K}, {@code UNLIMITED}. */
    @Column(name = "tier")
    private String tier;

    /** Destinatarios únicos que permite el tier en 24 h. {@code null} ⇒ se usa el de configuración. */
    @Column(name = "limite_diario")
    private Integer limiteDiario;

    @Column(name = "activo", nullable = false)
    private boolean activo = true;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    protected NumeroWhatsAppEntity() {
    }

    public NumeroWhatsAppEntity(UUID id, String phoneNumberId, String tier, Integer limiteDiario) {
        this.id = id;
        this.phoneNumberId = phoneNumberId;
        this.tier = tier;
        this.limiteDiario = limiteDiario;
    }

    public UUID getId() {
        return id;
    }

    public String getPhoneNumberId() {
        return phoneNumberId;
    }

    public String getTier() {
        return tier;
    }

    public Integer getLimiteDiario() {
        return limiteDiario;
    }

    public boolean isActivo() {
        return activo;
    }
}
