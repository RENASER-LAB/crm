package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Un ticket por (asistente, día). Al reemitir, el anterior queda con {@code invalidado_en} y su
 * token responde {@code INVALIDO} al escanearse.
 */
@Entity
@Table(name = "ticket_checkin")
public class TicketCheckin extends EntidadBase {

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    @Column(name = "dia_evento_id", nullable = false)
    private UUID diaEventoId;

    @Column(nullable = false)
    private String token;

    @Column(name = "emitido_en", nullable = false)
    private Instant emitidoEn;

    @Column(name = "expira_en", nullable = false)
    private Instant expiraEn;

    @Column(name = "invalidado_en")
    private Instant invalidadoEn;

    protected TicketCheckin() {
    }

    public TicketCheckin(UUID id, UUID asistenteId, UUID diaEventoId, String token,
                         Instant emitidoEn, Instant expiraEn) {
        super(id);
        this.asistenteId = asistenteId;
        this.diaEventoId = diaEventoId;
        this.token = token;
        this.emitidoEn = emitidoEn;
        this.expiraEn = expiraEn;
    }

    public void invalidar(Instant cuando) {
        if (this.invalidadoEn == null) {
            this.invalidadoEn = cuando;
        }
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getDiaEventoId() {
        return diaEventoId;
    }

    public String getToken() {
        return token;
    }

    public Instant getEmitidoEn() {
        return emitidoEn;
    }

    public Instant getExpiraEn() {
        return expiraEn;
    }

    public Instant getInvalidadoEn() {
        return invalidadoEn;
    }

    /** El día ahora termina más tarde: la entrada vale hasta el nuevo fin. Nunca acorta. */
    public void extenderHasta(Instant nuevoFin) {
        if (nuevoFin.isAfter(expiraEn)) {
            this.expiraEn = nuevoFin;
        }
    }

    public boolean estaInvalidado() {
        return invalidadoEn != null;
    }
}
