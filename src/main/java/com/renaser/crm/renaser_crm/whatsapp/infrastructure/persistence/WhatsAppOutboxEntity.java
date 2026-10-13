package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Todo intento de salida, haya salido o no. Incluye los rechazados por el gate: la pregunta
 * «¿por qué esta persona no recibió el recordatorio?» se responde desde aquí.
 *
 * <p><b>Nunca contiene tokens</b> ni credenciales del proveedor.
 */
@Entity
@Table(name = "whatsapp_outbox")
public class WhatsAppOutboxEntity {

    @Id
    private UUID id;

    @Column(name = "conversacion_id")
    private UUID conversacionId;

    @Column(name = "asistente_id")
    private UUID asistenteId;

    @Column(name = "telefono_normalizado", nullable = false)
    private String telefonoNormalizado;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false)
    private TipoMensajeCanal tipo;

    @Column(name = "plantilla")
    private String plantilla;

    @Enumerated(EnumType.STRING)
    @Column(name = "origen", nullable = false)
    private OrigenEnvio origen;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoOutbox estado;

    @Column(name = "provider_message_id")
    private String providerMessageId;

    @Column(name = "motivo")
    private String motivo;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    @Column(name = "enviado_en")
    private Instant enviadoEn;

    @Column(name = "actualizado_en")
    private Instant actualizadoEn = Instant.now();

    @Column(name = "intentos", nullable = false)
    private int intentos;

    @Column(name = "error")
    private String error;

    protected WhatsAppOutboxEntity() {
    }

    public WhatsAppOutboxEntity(UUID id, UUID conversacionId, UUID asistenteId, String telefonoNormalizado,
                                TipoMensajeCanal tipo, String plantilla, OrigenEnvio origen, EstadoOutbox estado) {
        this.id = id;
        this.conversacionId = conversacionId;
        this.asistenteId = asistenteId;
        this.telefonoNormalizado = telefonoNormalizado;
        this.tipo = tipo;
        this.plantilla = plantilla;
        this.origen = origen;
        this.estado = estado;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getConversacionId() {
        return conversacionId;
    }

    public String getTelefonoNormalizado() {
        return telefonoNormalizado;
    }

    public TipoMensajeCanal getTipo() {
        return tipo;
    }

    public String getPlantilla() {
        return plantilla;
    }

    public OrigenEnvio getOrigen() {
        return origen;
    }

    public EstadoOutbox getEstado() {
        return estado;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public String getMotivo() {
        return motivo;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    /** El proveedor aceptó el mensaje. Aceptado, no entregado. */
    public void marcarAceptado(String providerMessageId) {
        this.estado = EstadoOutbox.ACEPTADO;
        this.providerMessageId = providerMessageId;
        this.enviadoEn = Instant.now();
        this.actualizadoEn = Instant.now();
    }

    public void marcarFallido(String motivo) {
        this.estado = EstadoOutbox.FAILED;
        this.motivo = recortar(motivo);
        this.actualizadoEn = Instant.now();
    }

    /** Entregado al servicio de conversación y aún sin resultado del proveedor (fase NUEVO). */
    public void marcarDelegado(String motivo) {
        this.estado = EstadoOutbox.DIFERIDO;
        this.motivo = recortar(motivo);
        this.actualizadoEn = Instant.now();
    }

    /** Estado de entrega llegado por webhook. */
    public void actualizarEntrega(EstadoOutbox nuevo) {
        this.estado = nuevo;
        this.actualizadoEn = Instant.now();
    }

    public void setMotivo(String motivo) {
        this.motivo = recortar(motivo);
        this.actualizadoEn = Instant.now();
    }

    private static String recortar(String texto) {
        return texto == null ? null : texto.substring(0, Math.min(texto.length(), 500));
    }
}
