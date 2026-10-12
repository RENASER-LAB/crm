package com.renaser.crm.renaser_crm.campanas.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Algo del HTML que no cuadra con el evento. Nunca se corrige solo (constitución VII): o llega una
 * versión nueva y queda {@code RESUELTO}, o una persona lo descarta con motivo y queda firmado.
 */
@Entity
@Table(name = "campana_hallazgo")
public class Hallazgo extends EntidadBase {

    public enum Tipo {
        DIA_SEMANA_INCORRECTO,
        FECHA_FUERA_DEL_EVENTO,
        ANIO_INCORRECTO,
        MES_INCORRECTO,
        HORA_DISTINTA,
        SEDE_DISTINTA,
        FORMULARIO_INCOMPLETO,
        DIA_DE_CAMPANA_AUSENTE,
        OFRECE_OTROS_DIAS,
        /**
         * Flyers (specs/003): un teléfono, un enlace o un QR en el texto de la imagen. Para actuar
         * está el botón del anuncio; la imagen no lleva ninguno. Lo detecta la revisión
         * determinista, no la IA, así que el agente no lo conoce.
         */
        CONTACTO_EN_IMAGEN,
        OTRO
    }

    public enum Severidad { BLOQUEANTE, AVISO }

    public enum Origen { DETERMINISTA, IA }

    public enum Estado { ABIERTO, DESCARTADO, RESUELTO }

    public static final int MOTIVO_MIN = 5;
    public static final int MOTIVO_MAX = 500;

    @Column(name = "revision_id", nullable = false)
    private UUID revisionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Tipo tipo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Severidad severidad;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Origen origen;

    @Column(nullable = false)
    private String fragmento;

    @Column(nullable = false)
    private String esperado;

    @Column(nullable = false)
    private String sugerencia;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "motivo_descarte")
    private String motivoDescarte;

    @Column(name = "descartado_por")
    private String descartadoPor;

    @Column(name = "descartado_en")
    private Instant descartadoEn;

    protected Hallazgo() {
    }

    public Hallazgo(UUID id, UUID revisionId, Tipo tipo, Severidad severidad, Origen origen,
                    String fragmento, String esperado, String sugerencia) {
        super(id);
        this.revisionId = revisionId;
        this.tipo = tipo;
        this.severidad = severidad;
        this.origen = origen;
        this.fragmento = fragmento;
        this.esperado = esperado;
        this.sugerencia = sugerencia;
        this.estado = Estado.ABIERTO;
    }

    public void descartar(String motivo, String actor, Instant ahora) {
        String limpio = motivo == null ? "" : motivo.strip();
        if (limpio.length() < MOTIVO_MIN || limpio.length() > MOTIVO_MAX) {
            throw new IllegalArgumentException("El motivo tiene que tener entre " + MOTIVO_MIN
                    + " y " + MOTIVO_MAX + " caracteres");
        }
        if (estado != Estado.ABIERTO) {
            throw new OperacionNoPermitidaException("El hallazgo ya no está abierto");
        }
        // Un formulario sin conectar no es una opinión que se pueda discutir: aprobarlo publica una
        // landing que no registra a nadie en el CRM. Se corrige subiendo otra versión.
        if (tipo == Tipo.FORMULARIO_INCOMPLETO) {
            throw new OperacionNoPermitidaException("El formulario sin conectar no se puede descartar: "
                    + "sin esos campos la landing no registra a nadie en el CRM. Sube una versión corregida");
        }
        this.estado = Estado.DESCARTADO;
        this.motivoDescarte = limpio;
        this.descartadoPor = actor;
        this.descartadoEn = ahora;
    }

    /** Lo deja atrás una versión nueva, que se revisa desde cero. */
    public void resolver() {
        if (estado == Estado.ABIERTO) {
            this.estado = Estado.RESUELTO;
        }
    }

    public boolean bloquea() {
        return estado == Estado.ABIERTO && severidad == Severidad.BLOQUEANTE;
    }

    public UUID getRevisionId() { return revisionId; }
    public Tipo getTipo() { return tipo; }
    public Severidad getSeveridad() { return severidad; }
    public Origen getOrigen() { return origen; }
    public String getFragmento() { return fragmento; }
    public String getEsperado() { return esperado; }
    public String getSugerencia() { return sugerencia; }
    public Estado getEstado() { return estado; }
    public String getMotivoDescarte() { return motivoDescarte; }
    public String getDescartadoPor() { return descartadoPor; }
    public Instant getDescartadoEn() { return descartadoEn; }
}
