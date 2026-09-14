package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.dto.ModoCheckin;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Entrada efectiva de una persona. {@code ticket_id} es UNIQUE: el segundo escaneo no se consulta,
 * se intenta insertar y la base decide.
 */
@Entity
@Table(name = "escaneo")
public class Escaneo extends EntidadBase {

    @Column(name = "ticket_id", nullable = false, unique = true)
    private UUID ticketId;

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    @Column(name = "dia_evento_id", nullable = false)
    private UUID diaEventoId;

    @Column(name = "escaneado_en", nullable = false)
    private Instant escaneadoEn;

    @Column(name = "registrado_en", nullable = false)
    private Instant registradoEn;

    @Column(name = "dispositivo_id")
    private String dispositivoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ModoCheckin modo;

    private String motivo;

    @Column(name = "staff_usuario")
    private String staffUsuario;

    protected Escaneo() {
    }

    public Escaneo(UUID ticketId, UUID asistenteId, UUID diaEventoId, Instant escaneadoEn,
                   Instant registradoEn, String dispositivoId, ModoCheckin modo, String motivo,
                   String staffUsuario) {
        super(UUID.randomUUID());
        this.ticketId = ticketId;
        this.asistenteId = asistenteId;
        this.diaEventoId = diaEventoId;
        this.escaneadoEn = escaneadoEn;
        this.registradoEn = registradoEn;
        this.dispositivoId = dispositivoId;
        this.modo = modo;
        this.motivo = motivo;
        this.staffUsuario = staffUsuario;
    }

    public UUID getTicketId() {
        return ticketId;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getDiaEventoId() {
        return diaEventoId;
    }

    public Instant getEscaneadoEn() {
        return escaneadoEn;
    }

    public Instant getRegistradoEn() {
        return registradoEn;
    }

    public String getDispositivoId() {
        return dispositivoId;
    }

    public ModoCheckin getModo() {
        return modo;
    }

    public String getMotivo() {
        return motivo;
    }

    public String getStaffUsuario() {
        return staffUsuario;
    }
}
