package com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * La agenda. <b>Fuente de verdad del scheduling</b>: no hay timers en memoria ni
 * {@code Thread.sleep}; si el proceso se reinicia, la agenda sigue intacta.
 *
 * <p>{@code offsetMin} forma parte de la clave de idempotencia porque
 * {@code recordatorio_evento} se reutiliza a −2 h y −1 h del mismo día: sin él, el segundo
 * recordatorio chocaría con el primero y nunca se programaría.
 */
@Entity
@Table(name = "envio_programado")
public class EnvioProgramadoEntity {

    @Id
    private UUID id;

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    /** Nulo en {@code confirmacion_registro}: la confirmación no pertenece a un día. */
    @Column(name = "dia_evento_id")
    private UUID diaEventoId;

    @Column(name = "evento_id")
    private UUID eventoId;

    @Column(name = "plantilla", nullable = false)
    private String plantilla;

    @Column(name = "offset_min", nullable = false)
    private int offsetMin;

    @Column(name = "send_at", nullable = false)
    private Instant sendAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoEnvio estado = EstadoEnvio.PENDIENTE;

    @Column(name = "intentos", nullable = false)
    private int intentos;

    @Column(name = "motivo")
    private String motivo;

    @Column(name = "outbox_id")
    private UUID outboxId;

    /** Sólo para {@code qr_acceso}: el PNG se pide a P2 en el momento del envío. */
    @Column(name = "ticket_id")
    private UUID ticketId;

    /** La hora de envío ya había pasado al programar. Se marca para poder auditarlo. */
    @Column(name = "tarde", nullable = false)
    private boolean tarde;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    @Column(name = "reclamado_en")
    private Instant reclamadoEn;

    @Column(name = "reclamado_por")
    private String reclamadoPor;

    @Column(name = "resuelto_en")
    private Instant resueltoEn;

    protected EnvioProgramadoEntity() {
    }

    public EnvioProgramadoEntity(UUID id, UUID asistenteId, UUID diaEventoId, UUID eventoId,
                                 String plantilla, int offsetMin, Instant sendAt, boolean tarde) {
        this.id = id;
        this.asistenteId = asistenteId;
        this.diaEventoId = diaEventoId;
        this.eventoId = eventoId;
        this.plantilla = plantilla;
        this.offsetMin = offsetMin;
        this.sendAt = sendAt;
        this.tarde = tarde;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getDiaEventoId() {
        return diaEventoId;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    public String getPlantilla() {
        return plantilla;
    }

    public int getOffsetMin() {
        return offsetMin;
    }

    public Instant getSendAt() {
        return sendAt;
    }

    public EstadoEnvio getEstado() {
        return estado;
    }

    public String getMotivo() {
        return motivo;
    }

    public UUID getTicketId() {
        return ticketId;
    }

    public void setTicketId(UUID ticketId) {
        this.ticketId = ticketId;
    }

    public boolean isTarde() {
        return tarde;
    }

    public int getIntentos() {
        return intentos;
    }

    public void resolver(EstadoEnvio estado, String motivo, UUID outboxId) {
        this.estado = estado;
        this.motivo = recortar(motivo);
        this.outboxId = outboxId;
        this.intentos = this.intentos + 1;
        this.resueltoEn = Instant.now();
    }

    /** Vuelve a la cola: el tier no alcanzaba hoy, no es un fallo del mensaje. */
    public void diferir(String motivo, Instant reintentarEn) {
        this.estado = EstadoEnvio.PENDIENTE;
        this.motivo = recortar(motivo);
        this.intentos = this.intentos + 1;
        this.sendAt = reintentarEn;
        this.reclamadoEn = null;
        this.reclamadoPor = null;
    }

    private static String recortar(String texto) {
        return texto == null ? null : texto.substring(0, Math.min(texto.length(), 500));
    }
}
