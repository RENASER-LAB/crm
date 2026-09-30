package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Alguien que escribió o preguntó y todavía no está inscrito (V12). Las reglas —que la
 * temperatura solo suba, quién no cuenta como interesado— viven en {@link Interesados}.
 */
@Entity
@Table(name = "interesado")
public class Interesado extends EntidadBase {

    /**
     * Lo que va en {@code evento_clave} cuando no hay evento. Centinela y no NULL por la clave
     * única: con NULL, dos «hola» del mismo teléfono serían dos filas. Ver V12.
     */
    static final UUID SIN_EVENTO = new UUID(0L, 0L);

    @Column(name = "telefono_normalizado", nullable = false)
    private String telefonoNormalizado;

    private String nombre;

    @Column(name = "evento_id")
    private UUID eventoId;

    @Column(name = "evento_clave", nullable = false)
    private UUID eventoClave;

    @Column(nullable = false)
    private String origen;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Temperatura temperatura;

    @Column(name = "primer_contacto", nullable = false)
    private Instant primerContacto;

    @Column(name = "ultimo_contacto", nullable = false)
    private Instant ultimoContacto;

    @Column(name = "convertido_en")
    private Instant convertidoEn;

    @Column(name = "asistente_id")
    private UUID asistenteId;

    /** La campaña del enlace {@code (c:…)} con el que escribió (V17). null: no vino por una campaña. */
    @Column(name = "campana_id")
    private UUID campanaId;

    /** La variante de ese enlace; null si fue el enlace general de la campaña. */
    @Column(name = "variante_id")
    private UUID varianteId;

    protected Interesado() {
    }

    Interesado(UUID id, String telefonoNormalizado, UUID eventoId, String origen, Temperatura temperatura,
               Instant ahora) {
        super(id);
        this.telefonoNormalizado = telefonoNormalizado;
        this.eventoId = eventoId;
        this.eventoClave = clave(eventoId);
        this.origen = origen;
        this.temperatura = temperatura;
        this.primerContacto = ahora;
        this.ultimoContacto = ahora;
    }

    static UUID clave(UUID eventoId) {
        return eventoId == null ? SIN_EVENTO : eventoId;
    }

    /**
     * Volvió a hacer algo. La temperatura solo sube, y el origen acompaña a la temperatura: dice
     * qué hizo la persona para llegar a donde está.
     */
    void contacto(String origen, Temperatura temperatura, String nombre, Instant ahora) {
        if (temperatura != null && temperatura.compareTo(this.temperatura) > 0) {
            this.temperatura = temperatura;
            this.origen = origen;
        }
        if (nombre != null && !nombre.isBlank()) {
            this.nombre = nombre.strip();
        }
        if (ahora.isAfter(ultimoContacto)) {
            this.ultimoContacto = ahora;
        }
    }

    /**
     * Escribió con el enlace de una campaña. Gana la última: es por donde la persona va ahora, y la
     * que el bot usará si vuelve a escribir sin el código. Sin campaña no borra la que hubiera.
     */
    void vinoDe(UUID campanaId, UUID varianteId) {
        if (campanaId != null) {
            this.campanaId = campanaId;
            this.varianteId = varianteId;
        }
    }

    void convertir(UUID asistenteId, Instant ahora) {
        if (convertidoEn == null) {
            this.convertidoEn = ahora;
            this.asistenteId = asistenteId;
        }
    }

    public String getTelefonoNormalizado() {
        return telefonoNormalizado;
    }

    public String getNombre() {
        return nombre;
    }

    /** null: escribió sin elegir evento. */
    public UUID getEventoId() {
        return eventoId;
    }

    public String getOrigen() {
        return origen;
    }

    public Temperatura getTemperatura() {
        return temperatura;
    }

    public Instant getPrimerContacto() {
        return primerContacto;
    }

    public Instant getUltimoContacto() {
        return ultimoContacto;
    }

    /** null mientras no se inscriba. */
    public Instant getConvertidoEn() {
        return convertidoEn;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public UUID getCampanaId() {
        return campanaId;
    }

    public UUID getVarianteId() {
        return varianteId;
    }
}
