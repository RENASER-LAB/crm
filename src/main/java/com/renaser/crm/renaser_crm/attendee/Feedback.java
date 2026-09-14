package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Respuesta al flow {@code feedback_evento}. Una por asistente (tabla de {@code V3__p2_*}). */
@Entity
@Table(name = "feedback")
public class Feedback extends EntidadBase {

    @Column(name = "asistente_id", nullable = false, unique = true)
    private UUID asistenteId;

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    private Integer calificacion;

    private String bien;

    private String mejorar;

    @Column(name = "recibido_en", nullable = false)
    private Instant recibidoEn;

    protected Feedback() {
    }

    public Feedback(UUID asistenteId, UUID eventoId, Integer calificacion, String bien,
                    String mejorar, Instant recibidoEn) {
        super(UUID.randomUUID());
        this.asistenteId = asistenteId;
        this.eventoId = eventoId;
        this.calificacion = calificacion;
        this.bien = bien;
        this.mejorar = mejorar;
        this.recibidoEn = recibidoEn;
    }

    public void actualizar(Integer calificacion, String bien, String mejorar, Instant cuando) {
        this.calificacion = calificacion;
        this.bien = bien;
        this.mejorar = mejorar;
        this.recibidoEn = cuando;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    public Integer getCalificacion() {
        return calificacion;
    }

    public String getBien() {
        return bien;
    }

    public String getMejorar() {
        return mejorar;
    }

    public Instant getRecibidoEn() {
        return recibidoEn;
    }
}
