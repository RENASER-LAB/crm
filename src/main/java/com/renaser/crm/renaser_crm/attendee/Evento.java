package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Evento.
 *
 * <p><b>Quién manda en su configuración</b> lo dice {@link #isConfigEnCrm()}: los eventos de antes
 * leen sus horarios de mensajes de {@code vault/eventos/<slug>.md}; los creados o editados en el
 * CRM, de estas columnas (ver V8).
 */
@Entity
@Table(name = "evento")
public class Evento extends EntidadBase {

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(nullable = false)
    private String nombre;

    private String sede;

    private Double lat;

    private Double lng;

    @Column(name = "cierre_registro_min", nullable = false)
    private int cierreRegistroMin;

    @Column(name = "tope_mensajes_dia", nullable = false)
    private int topeMensajesDia;

    @Column(name = "zona_horaria", nullable = false)
    private String zonaHoraria;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    private String descripcion;

    private String direccion;

    @Column(name = "maps_url")
    private String mapsUrl;

    @Column(nullable = false)
    private boolean publicado = true;

    @Column(name = "config_en_crm", nullable = false)
    private boolean configEnCrm;

    /** Atiende su enlace de WhatsApp: la persona se inscribe en el chat (V10). Apagado por defecto. */
    @Column(name = "inscripcion_whatsapp", nullable = false)
    private boolean inscripcionWhatsapp;

    /**
     * Si nada coincide y el agente iba a pasar al equipo, antes intenta una respuesta con IA usando
     * solo los datos del evento y sus respuestas configuradas (V13). Apagado por defecto.
     */
    @Column(name = "respuesta_ia", nullable = false)
    private boolean respuestaIa;

    /** Minutos antes del inicio, separados por comas. {@code null} = valor por defecto. */
    @Column(name = "recordatorios_min")
    private String recordatoriosMin;

    @Column(name = "qr_min")
    private Integer qrMin;

    @Column(name = "encuesta_post_min")
    private Integer encuestaPostMin;

    protected Evento() {
    }

    public Evento(UUID id, String slug, String nombre, String sede, Double lat, Double lng,
                  int cierreRegistroMin, int topeMensajesDia, String zonaHoraria, Instant creadoEn) {
        super(id);
        this.slug = slug;
        this.nombre = nombre;
        this.sede = sede;
        this.lat = lat;
        this.lng = lng;
        this.cierreRegistroMin = cierreRegistroMin;
        this.topeMensajesDia = topeMensajesDia;
        this.zonaHoraria = zonaHoraria;
        this.creadoEn = creadoEn;
    }

    public void actualizarDesdeVault(String nombre, String sede, Double lat, Double lng,
                                     int cierreRegistroMin, int topeMensajesDia) {
        this.nombre = nombre;
        this.sede = sede;
        this.lat = lat;
        this.lng = lng;
        this.cierreRegistroMin = cierreRegistroMin;
        this.topeMensajesDia = topeMensajesDia;
    }

    /** Lo que ve y edita el equipo: nombre, descripción y si aparece en el registro público. */
    public void actualizarGeneral(String nombre, String descripcion, boolean publicado) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.publicado = publicado;
    }

    public void actualizarLugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
        this.sede = sede;
        this.direccion = direccion;
        this.mapsUrl = mapsUrl;
        this.lat = lat;
        this.lng = lng;
    }

    /**
     * Fija la secuencia de mensajes y hace del CRM la fuente de verdad de este evento: a partir de
     * aquí la nota del vault ya no manda sobre él.
     */
    public void configurarMensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                                     int topeMensajesDia, int cierreRegistroMin) {
        this.recordatoriosMin = recordatoriosMin.stream().map(String::valueOf)
                .collect(Collectors.joining(","));
        this.qrMin = qrMin;
        this.encuestaPostMin = encuestaPostMin;
        this.topeMensajesDia = topeMensajesDia;
        this.cierreRegistroMin = cierreRegistroMin;
        this.configEnCrm = true;
    }

    public String getSlug() {
        return slug;
    }

    public String getNombre() {
        return nombre;
    }

    public String getSede() {
        return sede;
    }

    public Double getLat() {
        return lat;
    }

    public Double getLng() {
        return lng;
    }

    public int getCierreRegistroMin() {
        return cierreRegistroMin;
    }

    public int getTopeMensajesDia() {
        return topeMensajesDia;
    }

    public ZoneId getZona() {
        return ZoneId.of(zonaHoraria);
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public String getDireccion() {
        return direccion;
    }

    public String getMapsUrl() {
        return mapsUrl;
    }

    public void permitirInscripcionPorWhatsApp(boolean permitir) {
        this.inscripcionWhatsapp = permitir;
    }

    public boolean isInscripcionWhatsapp() {
        return inscripcionWhatsapp;
    }

    public void permitirRespuestaIa(boolean permitir) {
        this.respuestaIa = permitir;
    }

    public boolean isRespuestaIa() {
        return respuestaIa;
    }

    public boolean isPublicado() {
        return publicado;
    }

    public boolean isConfigEnCrm() {
        return configEnCrm;
    }

    /** Vacía si no se fijaron: quien la lee decide el valor por defecto. */
    public List<Integer> getRecordatoriosMin() {
        if (recordatoriosMin == null || recordatoriosMin.isBlank()) {
            return List.of();
        }
        return Arrays.stream(recordatoriosMin.split(",")).map(String::trim).map(Integer::valueOf).toList();
    }

    public Integer getQrMin() {
        return qrMin;
    }

    public Integer getEncuestaPostMin() {
        return encuestaPostMin;
    }
}
