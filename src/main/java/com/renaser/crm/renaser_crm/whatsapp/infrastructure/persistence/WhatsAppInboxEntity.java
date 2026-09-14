package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoInbox;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoEntradaInbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Recepción durable de un webhook. Se escribe <b>antes</b> del ACK 200 y sobrevive a que el
 * proceso muera justo después: el procesamiento de negocio se hace luego, desde esta tabla.
 *
 * <p>{@code providerMessageId} es UNIQUE: es la idempotencia del contrato.
 */
@Entity
@Table(name = "whatsapp_inbox")
public class WhatsAppInboxEntity {

    @Id
    private UUID id;

    @Column(name = "provider_message_id", nullable = false, unique = true)
    private String providerMessageId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_entrada", nullable = false)
    private TipoEntradaInbox tipoEntrada;

    @Column(name = "telefono_normalizado")
    private String telefonoNormalizado;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoInbox estado = EstadoInbox.RECIBIDO;

    @Column(name = "intentos", nullable = false)
    private int intentos;

    @Column(name = "error")
    private String error;

    @Column(name = "recibido_en", nullable = false)
    private Instant recibidoEn = Instant.now();

    @Column(name = "reclamado_en")
    private Instant reclamadoEn;

    @Column(name = "procesado_en")
    private Instant procesadoEn;

    protected WhatsAppInboxEntity() {
    }

    public WhatsAppInboxEntity(UUID id, String providerMessageId, TipoEntradaInbox tipoEntrada,
                               String telefonoNormalizado, String payload) {
        this.id = id;
        this.providerMessageId = providerMessageId;
        this.tipoEntrada = tipoEntrada;
        this.telefonoNormalizado = telefonoNormalizado;
        this.payload = payload;
    }

    public UUID getId() {
        return id;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public TipoEntradaInbox getTipoEntrada() {
        return tipoEntrada;
    }

    public String getTelefonoNormalizado() {
        return telefonoNormalizado;
    }

    public String getPayload() {
        return payload;
    }

    public EstadoInbox getEstado() {
        return estado;
    }

    public int getIntentos() {
        return intentos;
    }

    public String getError() {
        return error;
    }

    public Instant getRecibidoEn() {
        return recibidoEn;
    }

    public void marcarProcesado() {
        this.estado = EstadoInbox.PROCESADO;
        this.procesadoEn = Instant.now();
        this.error = null;
    }

    /** El texto del error se recorta: un stack trace completo en base de datos no sirve a nadie. */
    public void marcarError(String resumen) {
        this.estado = EstadoInbox.ERROR;
        this.intentos = this.intentos + 1;
        this.error = resumen == null ? null : resumen.substring(0, Math.min(resumen.length(), 500));
    }

    public void marcarReclamado(Instant cuando) {
        this.estado = EstadoInbox.PROCESANDO;
        this.reclamadoEn = cuando;
    }
}
