package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Un mensaje del chat del flyer de una campaña (specs/003, ampliación del 07/10, FR-040 a FR-042):
 * lo que pide la persona o lo que responde el agente. Se escribe una vez y no cambia.
 *
 * <p>Cada mensaje nombra la versión que se veía al pedir. La respuesta del agente apunta al mensaje
 * de la persona al que contesta y, si aplicó un cambio, a la versión que creó: esa versión no guarda
 * su base, porque V21 reserva {@code version_base_id} a las escritas a mano (R17). Las reglas que
 * V22 guarda como {@code CHECK} se comprueban aquí antes, para que el error diga qué falla.
 */
@Entity
@Immutable
@Table(name = "flyer_mensaje")
public class MensajeFlyer extends EntidadBase {

    public enum Autor { PERSONA, AGENTE }

    /** Qué hizo el agente con lo que se le pidió. */
    public enum Tipo {
        /** Aplicó el cambio y creó una versión nueva. */
        CAMBIO,
        /** El mensaje no pedía un cambio: contesta sin crear versión. */
        RESPUESTA,
        /** Lo pedido no cabe en el flyer (FR-041): lo explica y no crea versión. */
        NO_PERMITIDO
    }

    public static final int TEXTO_PERSONA_MAX = 500;
    public static final int TEXTO_AGENTE_MAX = 1000;
    public static final int ACTOR_MAX = 60;

    @Column(name = "campana_id", nullable = false)
    private UUID campanaId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Autor autor;

    @Column(nullable = false)
    private String texto;

    @Enumerated(EnumType.STRING)
    private Tipo tipo;

    @Column(name = "version_base_id", nullable = false)
    private UUID versionBaseId;

    @Column(name = "version_creada_id")
    private UUID versionCreadaId;

    @Column(name = "id_peticion")
    private UUID idPeticion;

    private String actor;

    @Column(name = "en_respuesta_a")
    private UUID enRespuestaA;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    protected MensajeFlyer() {
    }

    private MensajeFlyer(UUID id, UUID campanaId, Autor autor, String texto, Tipo tipo, UUID versionBaseId,
                         UUID versionCreadaId, UUID idPeticion, String actor, UUID enRespuestaA, Instant creadoEn) {
        super(id);
        this.campanaId = Objects.requireNonNull(campanaId, "campanaId");
        this.autor = autor;
        this.texto = texto;
        this.tipo = tipo;
        this.versionBaseId = Objects.requireNonNull(versionBaseId, "versionBaseId");
        this.versionCreadaId = versionCreadaId;
        this.idPeticion = idPeticion;
        this.actor = actor;
        this.enRespuestaA = enRespuestaA;
        this.creadoEn = Objects.requireNonNull(creadoEn, "creadoEn");
    }

    /**
     * Lo que pide la persona sobre la versión que ve. {@code idPeticion}: repetir el envío devuelve
     * lo guardado. {@code actor}: el nombre de Ajustes o «consola».
     */
    public static MensajeFlyer dePersona(UUID id, UUID campanaId, String texto, UUID versionBaseId, UUID idPeticion,
                                         String actor, Instant ahora) {
        String limpio = texto(texto, TEXTO_PERSONA_MAX);
        String quien = actor == null ? "" : actor.strip();
        if (quien.isEmpty() || caracteres(quien) > ACTOR_MAX) {
            throw new IllegalArgumentException("El mensaje necesita quién lo escribe, de hasta " + ACTOR_MAX + " caracteres");
        }
        return new MensajeFlyer(id, campanaId, Autor.PERSONA, limpio, null, versionBaseId, null,
                Objects.requireNonNull(idPeticion, "idPeticion"), quien, null, ahora);
    }

    /**
     * La respuesta del agente al mensaje {@code pregunta}. Solo un {@link Tipo#CAMBIO} lleva la
     * versión que creó.
     */
    public static MensajeFlyer delAgente(UUID id, MensajeFlyer pregunta, Tipo tipo, String texto,
                                         UUID versionCreadaId, Instant ahora) {
        Objects.requireNonNull(pregunta, "pregunta");
        if (pregunta.autor != Autor.PERSONA) {
            throw new IllegalArgumentException("El agente responde a un mensaje de la persona");
        }
        Objects.requireNonNull(tipo, "tipo");
        if (versionCreadaId != null && tipo != Tipo.CAMBIO) {
            throw new IllegalArgumentException("Solo un cambio crea una versión");
        }
        return new MensajeFlyer(id, pregunta.campanaId, Autor.AGENTE, texto(texto, TEXTO_AGENTE_MAX), tipo,
                pregunta.versionBaseId, versionCreadaId, null, null, pregunta.getId(), ahora);
    }

    private static String texto(String texto, int max) {
        String limpio = texto == null ? "" : texto.strip();
        if (limpio.isEmpty() || caracteres(limpio) > max) {
            throw new IllegalArgumentException("El mensaje tiene de 1 a " + max + " caracteres");
        }
        return limpio;
    }

    /** Como {@code char_length} de PostgreSQL: un emoji cuenta uno, no dos. */
    private static int caracteres(String texto) {
        return texto.codePointCount(0, texto.length());
    }

    public UUID getCampanaId() { return campanaId; }
    public Autor getAutor() { return autor; }
    public String getTexto() { return texto; }
    /** {@code null} en los de la persona. */
    public Tipo getTipo() { return tipo; }
    public UUID getVersionBaseId() { return versionBaseId; }
    /** {@code null} si no hubo cambio. */
    public UUID getVersionCreadaId() { return versionCreadaId; }
    /** {@code null} en los del agente. */
    public UUID getIdPeticion() { return idPeticion; }
    /** {@code null} en los del agente. */
    public String getActor() { return actor; }
    /** {@code null} en los de la persona. */
    public UUID getEnRespuestaA() { return enRespuestaA; }
    public Instant getCreadoEn() { return creadoEn; }
}
