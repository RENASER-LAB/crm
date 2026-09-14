package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.renaser.crm.renaser_crm.whatsapp.domain.DireccionMensaje;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensaje;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Traza de conversación. P1 registra lo que pasó por el canal; <b>la verdad del asistente
 * sigue siendo de P2</b>: aquí no hay estados ni decisiones de dominio.
 */
@Entity
@Table(name = "mensaje")
public class MensajeEntity {

    @Id
    private UUID id;

    @Column(name = "conversacion_id", nullable = false)
    private UUID conversacionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "direccion", nullable = false)
    private DireccionMensaje direccion;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false)
    private TipoMensaje tipo;

    @Column(name = "provider_message_id")
    private String providerMessageId;

    @Column(name = "texto")
    private String texto;

    @Column(name = "boton_id")
    private String botonId;

    @Column(name = "flow_id")
    private String flowId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "datos")
    private String datos;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    protected MensajeEntity() {
    }

    public MensajeEntity(UUID id, UUID conversacionId, DireccionMensaje direccion, TipoMensaje tipo) {
        this.id = id;
        this.conversacionId = conversacionId;
        this.direccion = direccion;
        this.tipo = tipo;
    }

    public UUID getId() {
        return id;
    }

    public void setProviderMessageId(String providerMessageId) {
        this.providerMessageId = providerMessageId;
    }

    public void setTexto(String texto) {
        this.texto = texto;
    }

    public void setBotonId(String botonId) {
        this.botonId = botonId;
    }

    public void setFlowId(String flowId) {
        this.flowId = flowId;
    }

    public void setDatos(String datos) {
        this.datos = datos;
    }
}
