package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.ports.PasoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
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

    /** La marca organizadora (V59): de ella son el evento y sus inscripciones. Los de antes son de Paraíso Renaser. */
    @Column(name = "marca_id", nullable = false)
    private UUID marcaId = MARCA_POR_DEFECTO;

    /** Archivado (V57): no se ofrece ni admite inscripciones, y conserva todo. {@code null} = activo. */
    @Column(name = "archivado_en")
    private Instant archivadoEn;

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

    /**
     * Recordatorios, ubicación y encuesta también para quien tiene entrada y no confirmó (V44). Los eventos
     * creados desde entonces nacen encendidos; los de antes, apagados.
     */
    @Column(name = "recordar_sin_confirmar", nullable = false)
    private boolean recordarSinConfirmar;

    /** Plantilla elegida para cada paso del flujo (V19). {@code null} = la de siempre. */
    @Column(name = "plantilla_confirmacion")
    private String plantillaConfirmacion;

    @Column(name = "plantilla_recordatorio")
    private String plantillaRecordatorio;

    @Column(name = "plantilla_ubicacion")
    private String plantillaUbicacion;

    @Column(name = "plantilla_qr")
    private String plantillaQr;

    @Column(name = "plantilla_encuesta")
    private String plantillaEncuesta;

    /**
     * Quién dirige el evento y su rol (V37, specs/011): se escriben una vez aquí y los heredan sus campañas,
     * su flyer y sus landings. Un evento de antes no los tiene: se muestra igual.
     */
    @Column(name = "quien_dirige")
    private String quienDirige;

    @Column(name = "quien_dirige_rol")
    private String quienDirigeRol;

    /** Paraíso Renaser (semilla de V58): la marca de los eventos que no dicen otra. */
    public static final UUID MARCA_POR_DEFECTO = UUID.fromString("0192a000-0000-7000-8000-000000000001");

    public static final int QUIEN_DIRIGE_MIN = 2;
    public static final int QUIEN_DIRIGE_MAX = 120;
    public static final int ROL_MAX = 80;
    /** El rol que se muestra cuando no se dijo otro. */
    public static final String ROL_POR_DEFECTO = "Facilitador";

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

    public void recordarSinConfirmar(boolean encendido) {
        this.recordarSinConfirmar = encendido;
    }

    public boolean isRecordarSinConfirmar() {
        return recordarSinConfirmar;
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

    /**
     * @param nombre {@code null} o en blanco lo deja sin dato; si viene, de 2 a 120 caracteres
     * @param rol    {@code null} o en blanco = «Facilitador»; hasta 80 caracteres
     */
    public void definirQuienDirige(String nombre, String rol) {
        String n = limpio(nombre);
        String r = limpio(rol);
        if (n != null && (n.length() < QUIEN_DIRIGE_MIN || n.length() > QUIEN_DIRIGE_MAX)) {
            throw new IllegalArgumentException("Quién dirige va de " + QUIEN_DIRIGE_MIN + " a " + QUIEN_DIRIGE_MAX
                    + " caracteres");
        }
        if (r != null && r.length() > ROL_MAX) {
            throw new IllegalArgumentException("El rol de quien dirige va hasta " + ROL_MAX + " caracteres");
        }
        this.quienDirige = n;
        this.quienDirigeRol = r;
    }

    public String getQuienDirige() {
        return quienDirige;
    }

    /** El guardado, o {@code null}: quien lo muestra pone {@link #ROL_POR_DEFECTO}. */
    public String getQuienDirigeRol() {
        return quienDirigeRol;
    }

    private static String limpio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip().replaceAll("\\s+", " ");
    }

    public UUID getMarcaId() {
        return marcaId;
    }

    public void asignarMarca(UUID marcaId) {
        this.marcaId = marcaId;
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

    public boolean isArchivado() {
        return archivadoEn != null;
    }

    public Instant getArchivadoEn() {
        return archivadoEn;
    }

    public void archivar(Instant cuando) {
        this.archivadoEn = cuando;
    }

    public void restaurar() {
        this.archivadoEn = null;
    }

    /** Lo que ve el público y el bot: publicado y no archivado. */
    public boolean isDisponible() {
        return publicado && archivadoEn == null;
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

    /** @param nombre {@code null} vuelve a la de siempre */
    public void elegirPlantilla(PasoPlantilla paso, String nombre) {
        switch (paso) {
            case CONFIRMACION -> plantillaConfirmacion = nombre;
            case RECORDATORIO -> plantillaRecordatorio = nombre;
            case UBICACION -> plantillaUbicacion = nombre;
            case QR -> plantillaQr = nombre;
            case ENCUESTA -> plantillaEncuesta = nombre;
        }
    }

    /**
     * Las plantillas elegidas en el CRM encima de las que vienen de otra parte (la nota del vault o
     * las de siempre): cada paso sin elección conserva la suya.
     */
    public PlantillasEvento plantillasSobre(PlantillasEvento base) {
        return new PlantillasEvento(
                plantillaConfirmacion == null ? base.confirmacion() : plantillaConfirmacion,
                plantillaRecordatorio == null ? base.recordatorio() : plantillaRecordatorio,
                plantillaUbicacion == null ? base.ubicacion() : plantillaUbicacion,
                plantillaQr == null ? base.qr() : plantillaQr,
                plantillaEncuesta == null ? base.encuesta() : plantillaEncuesta);
    }
}
