package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Algo de una versión del flyer que no cuadra con la campaña: una fecha, una hora, una sede, o un
 * teléfono, enlace o QR en la imagen (specs/003). Reutiliza los tipos, severidades y orígenes de
 * {@link Hallazgo}, la revisión de las landings.
 *
 * <p>Abierto y bloqueante, impide poner la versión en uso y descargarla. Sale de ahí de una sola
 * forma: una persona lo descarta con un motivo, que queda firmado. No hay {@code RESUELTO} como en
 * las landings: lo que corrige un hallazgo es una versión nueva, que se revisa desde cero.
 *
 * <p>Todos los tipos se pueden descartar, también {@code CONTACTO_EN_IMAGEN}, por si el detector
 * confunde una cifra con un teléfono (entrevista de T010). El motivo mide lo mismo que en las
 * landings: de {@value Hallazgo#MOTIVO_MIN} a {@value Hallazgo#MOTIVO_MAX} caracteres.
 */
@Entity
@Table(name = "flyer_hallazgo")
public class HallazgoFlyer extends EntidadBase {

    public enum Estado { ABIERTO, DESCARTADO }

    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID versionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Hallazgo.Tipo tipo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Hallazgo.Severidad severidad;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Hallazgo.Origen origen;

    /** El campo del contenido donde está: {@code titular}, {@code bajada}, {@code pie}… */
    @Column(nullable = false, updatable = false)
    private String campo;

    /** El texto literal que lo provoca, para que la consola pueda señalarlo. */
    @Column(nullable = false, updatable = false)
    private String fragmento;

    /** Lo que dice la campaña, por ejemplo «sábado 26 de setiembre». Nulo si no hay un «esperado». */
    @Column(updatable = false)
    private String esperado;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "motivo_descarte")
    private String motivoDescarte;

    @Column(name = "descartado_por")
    private String descartadoPor;

    @Column(name = "descartado_en")
    private Instant descartadoEn;

    protected HallazgoFlyer() {
    }

    public HallazgoFlyer(UUID id, UUID versionId, Hallazgo.Tipo tipo, Hallazgo.Severidad severidad,
                         Hallazgo.Origen origen, String campo, String fragmento, String esperado) {
        super(id);
        if (campo == null || campo.isBlank() || fragmento == null || fragmento.isBlank()) {
            throw new IllegalArgumentException("El hallazgo necesita el campo y el fragmento que lo provoca");
        }
        this.versionId = Objects.requireNonNull(versionId, "versionId");
        this.tipo = Objects.requireNonNull(tipo, "tipo");
        this.severidad = Objects.requireNonNull(severidad, "severidad");
        this.origen = Objects.requireNonNull(origen, "origen");
        this.campo = campo;
        this.fragmento = fragmento;
        this.esperado = esperado;
        this.estado = Estado.ABIERTO;
    }

    public void descartar(String motivo, String actor, Instant ahora) {
        String limpio = motivo == null ? "" : motivo.strip();
        if (limpio.length() < Hallazgo.MOTIVO_MIN || limpio.length() > Hallazgo.MOTIVO_MAX) {
            throw new IllegalArgumentException("El motivo tiene que tener entre " + Hallazgo.MOTIVO_MIN
                    + " y " + Hallazgo.MOTIVO_MAX + " caracteres");
        }
        if (actor == null || actor.isBlank()) {
            throw new IllegalArgumentException("Descartar un hallazgo queda firmado: falta quién lo hace");
        }
        if (estado != Estado.ABIERTO) {
            throw new OperacionNoPermitidaException("El hallazgo ya está descartado");
        }
        this.estado = Estado.DESCARTADO;
        this.motivoDescarte = limpio;
        this.descartadoPor = actor.strip();
        this.descartadoEn = Objects.requireNonNull(ahora, "ahora");
    }

    /** Abierto y bloqueante: la versión no se puede poner en uso ni descargar (FR-011). */
    public boolean bloquea() {
        return estado == Estado.ABIERTO && severidad == Hallazgo.Severidad.BLOQUEANTE;
    }

    public UUID getVersionId() { return versionId; }
    public Hallazgo.Tipo getTipo() { return tipo; }
    public Hallazgo.Severidad getSeveridad() { return severidad; }
    public Hallazgo.Origen getOrigen() { return origen; }
    public String getCampo() { return campo; }
    public String getFragmento() { return fragmento; }
    public String getEsperado() { return esperado; }
    public Estado getEstado() { return estado; }
    public String getMotivoDescarte() { return motivoDescarte; }
    public String getDescartadoPor() { return descartadoPor; }
    public Instant getDescartadoEn() { return descartadoEn; }
}
