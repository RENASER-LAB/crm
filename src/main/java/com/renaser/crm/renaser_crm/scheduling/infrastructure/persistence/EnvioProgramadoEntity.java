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

    /** Dia "no aplica": envios que no pertenecen a un dia concreto. */
    public static final UUID DIA_NO_APLICA = new UUID(0L, 0L);

    /** Ticket "no aplica": todo lo que no es la entrada. Mismo motivo que {@link #DIA_NO_APLICA}. */
    public static final UUID SIN_TICKET = new UUID(0L, 0L);

    @Id
    private UUID id;

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    /**
     * V1 lo declara NOT NULL. {@code confirmacion_registro} no pertenece a ningun dia, asi que
     * esas filas llevan {@link #DIA_NO_APLICA}.
     *
     * <p>Se prefirio el centinela a dejarlo nullable porque con NULL la restriccion unica no
     * protege nada (NULL <> NULL) y {@code NULLS NOT DISTINCT} no existe en H2, donde corre la
     * suite del equipo. Hacia fuera el centinela no se ve: {@link #getDiaEventoId()} devuelve null.
     */
    @Column(name = "dia_evento_id", nullable = false)
    private UUID diaEventoId;

    @Column(name = "evento_id")
    private UUID eventoId;

    @Column(name = "plantilla", nullable = false)
    private String plantilla;

    @Column(name = "offset_min", nullable = false)
    private int offsetMin;

    @Column(name = "send_at", nullable = false)
    private Instant sendAt;

    /** Hora planificada: diferir no la cambia; mover el día sí (V30). */
    @Column(name = "momento_logico")
    private Instant momentoLogico;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoEnvio estado = EstadoEnvio.PENDIENTE;

    @Column(name = "intentos", nullable = false)
    private int intentos;

    @Column(name = "motivo")
    private String motivo;

    @Column(name = "outbox_id")
    private UUID outboxId;

    /** Sólo para la entrada ({@link #SIN_TICKET} en el resto): el PNG se pide a P2 al enviar. */
    @Column(name = "ticket_id", nullable = false)
    private UUID ticketId = SIN_TICKET;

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

    /** V1 lo tiene y ContactoLookup de P2 resuelve el asistente por el. */
    @Column(name = "provider_message_id")
    private String providerMessageId;

    @Column(name = "enviado_en")
    private Instant enviadoEn;

    /** La persona lo pidió (su entrada otra vez): sale como respuesta, no como envío nuestro (V9). */
    @Column(name = "a_pedido", nullable = false)
    private boolean aPedido;

    protected EnvioProgramadoEntity() {
    }

    public EnvioProgramadoEntity(UUID id, UUID asistenteId, UUID diaEventoId, UUID eventoId,
                                 String plantilla, int offsetMin, Instant sendAt, boolean tarde) {
        this.id = id;
        this.asistenteId = asistenteId;
        this.diaEventoId = diaEventoId == null ? DIA_NO_APLICA : diaEventoId;
        this.eventoId = eventoId;
        this.plantilla = plantilla;
        this.offsetMin = offsetMin;
        this.sendAt = sendAt;
        this.momentoLogico = sendAt;
        this.tarde = tarde;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getDiaEventoId() {
        return DIA_NO_APLICA.equals(diaEventoId) ? null : diaEventoId;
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

    /** La hora planificada del envío, estable entre reintentos. */
    public Instant getMomentoLogico() {
        return momentoLogico != null ? momentoLogico : sendAt;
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

    /** {@code null} si la fila no lleva entrada; el centinela no sale de aquí. */
    public UUID getTicketId() {
        return SIN_TICKET.equals(ticketId) ? null : ticketId;
    }

    public void setTicketId(UUID ticketId) {
        this.ticketId = ticketId == null ? SIN_TICKET : ticketId;
    }

    public void marcarAPedido() {
        this.aPedido = true;
    }

    public boolean isAPedido() {
        return aPedido;
    }

    public boolean isTarde() {
        return tarde;
    }

    public int getIntentos() {
        return intentos;
    }

    public void marcarEnviado(String providerMessageId) {
        this.providerMessageId = providerMessageId;
        this.enviadoEn = Instant.now();
    }

    public void resolver(EstadoEnvio estado, String motivo, UUID outboxId) {
        this.estado = estado;
        this.motivo = recortar(motivo);
        this.outboxId = outboxId;
        this.intentos = this.intentos + 1;
        this.resueltoEn = Instant.now();
    }

    /** La hora del día cambió: sale a la nueva hora, con el mismo desfase. */
    public void moverA(Instant nuevoSendAt) {
        this.sendAt = nuevoSendAt;
        this.momentoLogico = nuevoSendAt;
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

    /**
     * Vuelve a la cola a una hora exacta sin contar como intento: la fila espera algo (la respuesta a una lección), no falló. También
     * mueve la hora planificada, para que lo que salga después tenga otra clave lógica que lo ya enviado en este despertar.
     */
    public void esperarHasta(String motivo, Instant cuando) {
        this.estado = EstadoEnvio.PENDIENTE;
        this.motivo = recortar(motivo);
        this.sendAt = cuando;
        this.momentoLogico = cuando;
        this.reclamadoEn = null;
        this.reclamadoPor = null;
    }

    private static String recortar(String texto) {
        return texto == null ? null : texto.substring(0, Math.min(texto.length(), 500));
    }
}
