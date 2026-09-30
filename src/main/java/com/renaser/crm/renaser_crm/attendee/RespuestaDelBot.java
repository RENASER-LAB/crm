package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Una respuesta que el equipo configuró para el bot: «si preguntan por X, responde Y», con hasta
 * 3 botones. Sin evento vale para cualquiera que escriba. Con campaña (V17) es un paso de la ruta
 * de esa campaña y solo lo ve quien viene de ella.
 *
 * <p>Disparadores y botones van como JSON en texto (V11); las reglas y la traducción al contrato
 * ({@code RespuestasBotSource.RespuestaBot}) viven en {@link RespuestasDelBot}. El evento se fija
 * al crearla: una respuesta no se muda de evento, porque sus botones pueden apuntar a otras del
 * mismo evento.
 */
@Entity
@Table(name = "bot_respuesta")
public class RespuestaDelBot extends EntidadBase {

    @Column(name = "evento_id")
    private UUID eventoId;

    /**
     * La campaña dueña de la respuesta, si es de la ruta de una campaña (V17). Lleva también el
     * {@code evento_id} de su campaña, para que «Inscribirme», «Ubicación» y «Horario» sepan de qué
     * evento hablan; por eso las consultas por evento filtran {@code campana_id IS NULL}.
     */
    @Column(name = "campana_id", updatable = false)
    private UUID campanaId;

    @Column(nullable = false)
    private String titulo;

    @Column(nullable = false)
    private String disparadores;

    @Column(nullable = false)
    private String texto;

    @Column(nullable = false)
    private String botones;

    @Column(nullable = false)
    private boolean activo;

    @Column(nullable = false)
    private int orden;

    /** Sale como opción en la tarjeta del evento: es la puerta de entrada de un flujo (V13). */
    @Column(nullable = false)
    private boolean inicio;

    /** Sugerida por la consola y todavía sin revisar: nace apagada (V13). Activarla la quita. */
    @Column(nullable = false)
    private boolean borrador;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected RespuestaDelBot() {
    }

    RespuestaDelBot(UUID id, UUID eventoId, int orden, Instant ahora) {
        this(id, eventoId, null, orden, ahora);
    }

    RespuestaDelBot(UUID id, UUID eventoId, UUID campanaId, int orden, Instant ahora) {
        super(id);
        this.eventoId = eventoId;
        this.campanaId = campanaId;
        this.orden = orden;
        this.activo = true;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    void cambiar(String titulo, String disparadores, String texto, String botones, boolean activo,
                 Instant ahora) {
        this.titulo = titulo;
        this.disparadores = disparadores;
        this.texto = texto;
        this.botones = botones;
        this.activo = activo;
        if (activo) {
            this.borrador = false;
        }
        this.actualizadoEn = ahora;
    }

    void activar(boolean activo, Instant ahora) {
        this.activo = activo;
        if (activo) {
            this.borrador = false;
        }
        this.actualizadoEn = ahora;
    }

    void marcarInicio(boolean inicio) {
        this.inicio = inicio;
    }

    void marcarBorrador() {
        this.borrador = true;
        this.activo = false;
    }

    void ordenar(int orden) {
        this.orden = orden;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    /** null: es del evento (o general), no de la ruta de una campaña. */
    public UUID getCampanaId() {
        return campanaId;
    }

    public String getTitulo() {
        return titulo;
    }

    public String getDisparadores() {
        return disparadores;
    }

    public String getTexto() {
        return texto;
    }

    public String getBotones() {
        return botones;
    }

    public boolean isActivo() {
        return activo;
    }

    public int getOrden() {
        return orden;
    }

    public boolean isInicio() {
        return inicio;
    }

    public boolean isBorrador() {
        return borrador;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public Instant getActualizadoEn() {
        return actualizadoEn;
    }
}
