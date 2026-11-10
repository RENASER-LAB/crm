package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Una plantilla de WhatsApp tal como la ve la consola (V19). El estado lo decide Meta: aquí solo se
 * copia, por el webhook o por la sincronización.
 *
 * <p>{@code ejemplos} y {@code botones} son listas JSON guardadas como texto.
 */
@Entity
@Table(name = "plantilla_whatsapp")
public class PlantillaWhatsApp {

    public enum Origen {
        /** Creada desde la consola. */
        CRM,
        /** Creada en el Administrador de WhatsApp; llegó por la sincronización. */
        META
    }

    @Id
    private UUID id;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false)
    private String idioma;

    @Column(nullable = false)
    private String categoria;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoRevision estado;

    @Column(name = "motivo_rechazo")
    private String motivoRechazo;

    private String cuerpo;

    @Column(nullable = false)
    private String ejemplos = "[]";

    @Column(nullable = false)
    private String botones = "[]";

    private String cabecera;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Origen origen;

    @Column(name = "meta_id")
    private String metaId;

    @Column(name = "creado_por", nullable = false)
    private String creadoPor;

    /** La cuenta del número en el bot (spec 032). {@code null}: la cuenta de WhatsApp por defecto del CRM. */
    @Column(name = "cuenta_id")
    private UUID cuentaId;

    /** {@code defecto} o el id de la cuenta: lo que hace que el UNIQUE valga por cuenta (un NULL no choca con otro). */
    @Column(name = "cuenta_clave", nullable = false)
    private String cuentaClave = "defecto";

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected PlantillaWhatsApp() {
    }

    /** De la cuenta de WhatsApp por defecto del CRM. */
    public PlantillaWhatsApp(UUID id, String nombre, String idioma, String categoria, EstadoRevision estado,
                             String cuerpo, String ejemplos, String botones, String cabecera, Origen origen,
                             String metaId, String creadoPor, Instant ahora) {
        this(id, nombre, idioma, categoria, estado, cuerpo, ejemplos, botones, cabecera, origen, metaId, creadoPor,
                ahora, null);
    }

    /** @param cuentaId la cuenta del número en el bot; {@code null} para la cuenta por defecto */
    public PlantillaWhatsApp(UUID id, String nombre, String idioma, String categoria, EstadoRevision estado,
                             String cuerpo, String ejemplos, String botones, String cabecera, Origen origen,
                             String metaId, String creadoPor, Instant ahora, UUID cuentaId) {
        this.cuentaId = cuentaId;
        this.cuentaClave = cuentaId == null ? "defecto" : cuentaId.toString();
        this.id = id;
        this.nombre = nombre;
        this.idioma = idioma;
        this.categoria = categoria;
        this.estado = estado;
        this.cuerpo = cuerpo;
        this.ejemplos = ejemplos == null ? "[]" : ejemplos;
        this.botones = botones == null ? "[]" : botones;
        this.cabecera = cabecera;
        this.origen = origen;
        this.metaId = metaId;
        this.creadoPor = creadoPor;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    /** @return true si el estado cambió */
    public boolean cambiarEstado(EstadoRevision nuevo, String motivo, Instant ahora) {
        boolean cambio = this.estado != nuevo;
        this.estado = nuevo;
        // El motivo solo tiene sentido mientras no está aprobada: al aprobarse se borra.
        this.motivoRechazo = nuevo == EstadoRevision.APROBADA || nuevo == EstadoRevision.EN_REVISION
                ? null : vacioANulo(motivo);
        this.actualizadoEn = ahora;
        return cambio;
    }

    /** Lo que trae la sincronización: Meta manda sobre el contenido, que pudo editarse allí. */
    public void copiarDeMeta(String categoria, String cuerpo, String botones, String cabecera, String metaId) {
        if (categoria != null) {
            this.categoria = categoria;
        }
        if (cuerpo != null) {
            this.cuerpo = cuerpo;
        }
        if (botones != null) {
            this.botones = botones;
        }
        this.cabecera = cabecera;
        if (metaId != null) {
            this.metaId = metaId;
        }
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() || "NONE".equalsIgnoreCase(texto.trim()) ? null : texto.trim();
    }

    public UUID getId() {
        return id;
    }

    public String getNombre() {
        return nombre;
    }

    public String getIdioma() {
        return idioma;
    }

    public String getCategoria() {
        return categoria;
    }

    public EstadoRevision getEstado() {
        return estado;
    }

    public String getMotivoRechazo() {
        return motivoRechazo;
    }

    public String getCuerpo() {
        return cuerpo;
    }

    public String getEjemplos() {
        return ejemplos;
    }

    public String getBotones() {
        return botones;
    }

    public String getCabecera() {
        return cabecera;
    }

    public Origen getOrigen() {
        return origen;
    }

    public String getMetaId() {
        return metaId;
    }

    public UUID getCuentaId() {
        return cuentaId;
    }

    public Instant getActualizadoEn() {
        return actualizadoEn;
    }
}
