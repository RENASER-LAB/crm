package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;

/** Un dato que el bot puede contar de un evento: cómo llegar, a qué hora abren, qué llevar. */
@Entity
@Table(name = "evento_info")
public class EventoInfo extends EntidadBase {

    /** A qué pregunta responde. Son las dos consultas que el agente sabe contestar. */
    public enum Tipo {
        UBICACION,
        HORARIO
    }

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Tipo tipo;

    @Column(nullable = false)
    private String texto;

    @Column(nullable = false)
    private int orden;

    protected EventoInfo() {
    }

    public EventoInfo(UUID id, UUID eventoId, Tipo tipo, String texto, int orden) {
        super(id);
        this.eventoId = eventoId;
        this.tipo = tipo;
        this.texto = texto;
        this.orden = orden;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    public Tipo getTipo() {
        return tipo;
    }

    public String getTexto() {
        return texto;
    }

    public int getOrden() {
        return orden;
    }
}
