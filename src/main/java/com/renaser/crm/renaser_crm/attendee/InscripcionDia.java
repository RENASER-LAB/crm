package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A qué días del evento va esta persona. UNIQUE (asistente, día). */
@Entity
@Table(name = "inscripcion_dia")
public class InscripcionDia extends EntidadBase {

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    @Column(name = "dia_evento_id", nullable = false)
    private UUID diaEventoId;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    /** Cuándo confirmó que va a este día (botón «Confirmo» de su entrada); {@code null} si no lo ha hecho. */
    @Column(name = "confirmado_en")
    private Instant confirmadoEn;

    protected InscripcionDia() {
    }

    public InscripcionDia(UUID asistenteId, UUID diaEventoId, Instant creadoEn) {
        super(Uuid7.nuevo());
        this.asistenteId = asistenteId;
        this.diaEventoId = diaEventoId;
        this.creadoEn = creadoEn;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getDiaEventoId() {
        return diaEventoId;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public Instant getConfirmadoEn() {
        return confirmadoEn;
    }

    /** Idempotente: confirmar dos veces conserva la primera hora. */
    public void confirmar(Instant cuando) {
        if (confirmadoEn == null) {
            confirmadoEn = cuando;
        }
    }
}
