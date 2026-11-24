package com.renaser.crm.renaser_crm.campanas.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Un esfuerzo de captación dentro de un evento, opcionalmente atado a uno de sus días (RENASER
 * WEEK: un evento, cuatro campañas, una por día). Sus landings son las {@link Variante}s.
 *
 * <p>Tiene código propio para su enlace de WhatsApp general, en el mismo espacio que los de las
 * variantes: {@code (c:<codigo>)} identifica una sola cosa.
 *
 * <p>Desde V37 (specs/011) dice también cuándo, dónde y cuánto: ciudad, cupos, modalidad, acceso y precio,
 * cómo llegar, quién dirige si cambia y la hora de registro ({@link CondicionesCampana}). Su {@code version}
 * sube con cada cambio: quien guarda con una vieja recibe un 409 en vez de pisar el cambio de otra persona.
 */
@Entity
@Table(name = "campana")
public class Campana extends EntidadBase {

    public enum Estado { ACTIVA, ARCHIVADA }

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Column(name = "dia_evento_id")
    private UUID diaEventoId;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false, updatable = false)
    private String codigo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "ruta_activa", nullable = false)
    private boolean rutaActiva;

    @Column(name = "saludo_wa")
    private String saludoWa;

    @Column(name = "creado_por", nullable = false)
    private String creadoPor;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    private String ciudad;

    /** {@code null} = sin límite. */
    private Integer cupos;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CondicionesCampana.Modalidad modalidad = CondicionesCampana.Modalidad.PRESENCIAL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CondicionesCampana.Acceso acceso = CondicionesCampana.Acceso.GRATIS;

    private BigDecimal precio;

    private String moneda;

    @Column(name = "enlace_pago")
    private String enlacePago;

    /** Cómo se cobra una campaña de pago (V45): con un enlace de afuera, como hasta ahora, o con el CRM. */
    @Enumerated(EnumType.STRING)
    @Column(name = "modo_cobro", nullable = false)
    private CondicionesCampana.ModoCobro modoCobro = CondicionesCampana.ModoCobro.ENLACE_EXTERNO;

    @Column(name = "como_llegar")
    private String comoLlegar;

    /** Solo si cambia para esta campaña; {@code null} = el del evento. */
    @Column(name = "quien_dirige")
    private String quienDirige;

    @Column(name = "hora_registro")
    private LocalTime horaRegistro;

    /**
     * Tipo de playbook de fábrica (V69, spec 039) si esta campaña es el modelo de uno; {@code null} en toda campaña real.
     * Un modelo no se publica ni sale en listas, KPIs ni feed.
     */
    private String playbook;

    @Version
    @Column(nullable = false)
    private long version;

    protected Campana() {
    }

    public Campana(UUID id, UUID eventoId, UUID diaEventoId, String nombre, String codigo, String saludoWa,
                   String actor, Instant ahora) {
        super(id);
        this.eventoId = eventoId;
        this.diaEventoId = diaEventoId;
        this.nombre = nombre;
        this.codigo = codigo;
        this.estado = Estado.ACTIVA;
        this.saludoWa = saludoWa;
        this.creadoPor = actor;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    public void editar(String nombre, UUID diaEventoId, String saludoWa, Instant ahora) {
        exigirActiva();
        this.nombre = nombre;
        this.diaEventoId = diaEventoId;
        this.saludoWa = saludoWa;
        this.actualizadoEn = ahora;
    }

    /**
     * Fija cuándo, dónde y cuánto. Se espera la {@link CondicionesCampana#normalizada()} y sin
     * {@link CondicionesCampana#errores()}: aquí solo se comprueba lo que la base rechazaría igual.
     */
    public void fijarCondiciones(CondicionesCampana c, Instant ahora) {
        exigirActiva();
        CondicionesCampana n = c.normalizada();
        if (!n.errores().isEmpty()) {
            throw new IllegalArgumentException(String.join(" ", n.errores().values()));
        }
        this.ciudad = n.ciudad();
        this.cupos = n.cupos();
        this.modalidad = n.modalidad();
        this.acceso = n.acceso();
        this.precio = n.precio();
        this.moneda = n.moneda();
        this.enlacePago = n.enlacePago();
        this.modoCobro = n.modoCobro();
        this.comoLlegar = n.comoLlegar();
        this.quienDirige = n.quienDirige();
        this.horaRegistro = n.horaRegistro();
        this.actualizadoEn = ahora;
    }

    public CondicionesCampana condiciones() {
        return new CondicionesCampana(ciudad, cupos, modalidad, acceso, precio, moneda, enlacePago, comoLlegar,
                quienDirige, horaRegistro, modoCobro);
    }

    /** Solo lo llama el sembrador de playbooks al crear el modelo. */
    public void marcarComoPlaybook(TipoDePlaybook tipo) {
        this.playbook = tipo.name();
    }

    public void cambiarRuta(boolean activa, Instant ahora) {
        exigirActiva();
        this.rutaActiva = activa;
        this.actualizadoEn = ahora;
    }

    public void archivar(Instant ahora) {
        this.estado = Estado.ARCHIVADA;
        this.rutaActiva = false;
        this.actualizadoEn = ahora;
    }

    public boolean archivada() {
        return estado == Estado.ARCHIVADA;
    }

    public void exigirActiva() {
        if (archivada()) {
            throw new OperacionNoPermitidaException("La campaña está archivada");
        }
    }

    public UUID getEventoId() { return eventoId; }
    public UUID getDiaEventoId() { return diaEventoId; }
    public String getNombre() { return nombre; }
    public String getCodigo() { return codigo; }
    public Estado getEstado() { return estado; }
    public boolean isRutaActiva() { return rutaActiva; }
    public String getSaludoWa() { return saludoWa; }
    public String getCreadoPor() { return creadoPor; }
    public Instant getCreadoEn() { return creadoEn; }
    public Instant getActualizadoEn() { return actualizadoEn; }
    public String getCiudad() { return ciudad; }
    public Integer getCupos() { return cupos; }
    public CondicionesCampana.Modalidad getModalidad() { return modalidad; }
    public CondicionesCampana.Acceso getAcceso() { return acceso; }
    public BigDecimal getPrecio() { return precio; }
    public String getMoneda() { return moneda; }
    public String getEnlacePago() { return enlacePago; }
    public String getComoLlegar() { return comoLlegar; }
    public String getQuienDirige() { return quienDirige; }
    public LocalTime getHoraRegistro() { return horaRegistro; }
    public long getVersion() { return version; }
    public String getPlaybook() { return playbook; }
    public boolean esPlaybook() { return playbook != null; }
    public boolean dePago() { return acceso == CondicionesCampana.Acceso.PAGO; }
    public CondicionesCampana.ModoCobro getModoCobro() { return modoCobro; }
}
