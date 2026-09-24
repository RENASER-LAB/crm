package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.renaser.crm.renaser_crm.whatsapp.domain.DireccionMensaje;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;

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
    private TipoMensajeCanal tipo;

    @Column(name = "provider_message_id")
    private String providerMessageId;

    @Column(name = "texto")
    private String texto;

    @Column(name = "boton_id")
    private String botonId;

    @Column(name = "flow_id")
    private String flowId;

    @Column(name = "plantilla")
    private String plantilla;

    @Column(name = "estado")
    private String estado;

    /** V1 la llama flow_datos y la guarda como texto: JSON serializado, no jsonb. */
    @Column(name = "flow_datos")
    private String flowDatos;

    /** Por que no salio: motivo del gate o error de Graph. Nulo si salio bien. */
    @Column(name = "motivo")
    private String motivo;

    /**
     * Instantanea de los parametros del envio, como JSON.
     *
     * <p>Se guarda al enviar y no se recalcula. {@code plantilla} no conserva el cuerpo de la
     * plantilla —solo nombre, idioma, categoria y estado—, asi que reconstruir el texto al leer
     * mostraria los datos de hoy y no los que recibio la persona.
     */
    @Column(name = "params")
    private String params;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    protected MensajeEntity() {
    }

    public MensajeEntity(UUID id, UUID conversacionId, DireccionMensaje direccion, TipoMensajeCanal tipo) {
        this.id = id;
        this.conversacionId = conversacionId;
        this.direccion = direccion;
        this.tipo = tipo;
    }

    public UUID getId() {
        return id;
    }

    public DireccionMensaje getDireccion() {
        return direccion;
    }

    public TipoMensajeCanal getTipo() {
        return tipo;
    }

    public String getTexto() {
        return texto;
    }

    public String getEstado() {
        return estado;
    }

    public Instant getCreadoEn() {
        return creadoEn;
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

    public void setDatos(String flowDatos) {
        this.flowDatos = flowDatos;
    }

    public void setEstado(String estado) {
        this.estado = estado;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }

    public void setParams(String params) {
        this.params = params;
    }

    public void setPlantilla(String plantilla) {
        this.plantilla = plantilla;
    }
}
