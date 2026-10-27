package com.renaser.crm.renaser_crm.pagos.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Lo que una persona debe por una campaña, y lo que pasó con eso. Es el agregado del núcleo de pagos: todas las
 * reglas del cobro viven aquí y no saben de ninguna pasarela, de Spring ni de la base.
 *
 * <ul>
 *   <li>Un pago solo cuenta si trae <b>el mismo importe y la misma moneda</b> que la orden.</li>
 *   <li>Un pago que llega después del vencimiento se respeta: el dinero ya entró.</li>
 *   <li>Un reembolso solo deshace una orden pagada.</li>
 * </ul>
 */
public final class OrdenPago {

    private final UUID id;
    private final CodigoOrden codigo;
    private final UUID asistenteId;
    private final UUID campanaId;
    private final UUID eventoId;
    private final UUID cuentaCobroId;
    private final String proveedor;
    private final Dinero importe;
    private final String claveIdempotencia;
    private final Instant creadaEn;
    private Instant venceEn;
    private final DatosFiscales datosFiscales;
    private EstadoOrden estado;
    private String referenciaProveedor;
    private Instruccion instruccion;
    private Instant pagadaEn;
    private String medio;
    private String numeroOperacion;
    private MetodoPago metodo;
    private String referenciaCip;
    private Instruccion instruccionCip;
    private int intentosYape;
    private String yapeCompra;
    private String yapeEstado;
    private Instant yapeDesde;

    @SuppressWarnings("java:S107") // reconstituir desde la base necesita todos los campos
    public OrdenPago(UUID id, CodigoOrden codigo, UUID asistenteId, UUID campanaId, UUID eventoId, UUID cuentaCobroId,
                     String proveedor, Dinero importe, String claveIdempotencia, Instant creadaEn, Instant venceEn,
                     DatosFiscales datosFiscales, EstadoOrden estado, String referenciaProveedor, Instruccion instruccion,
                     Instant pagadaEn, String medio, String numeroOperacion, MetodoPago metodo, String referenciaCip,
                     Instruccion instruccionCip, int intentosYape) {
        this.id = Objects.requireNonNull(id, "id");
        this.codigo = Objects.requireNonNull(codigo, "codigo");
        this.asistenteId = Objects.requireNonNull(asistenteId, "asistenteId");
        this.campanaId = Objects.requireNonNull(campanaId, "campanaId");
        this.eventoId = Objects.requireNonNull(eventoId, "eventoId");
        this.cuentaCobroId = Objects.requireNonNull(cuentaCobroId, "cuentaCobroId");
        this.proveedor = Objects.requireNonNull(proveedor, "proveedor");
        this.importe = Objects.requireNonNull(importe, "importe");
        this.claveIdempotencia = Objects.requireNonNull(claveIdempotencia, "claveIdempotencia");
        this.creadaEn = Objects.requireNonNull(creadaEn, "creadaEn");
        this.venceEn = Objects.requireNonNull(venceEn, "venceEn");
        this.datosFiscales = datosFiscales;
        this.estado = Objects.requireNonNull(estado, "estado");
        this.referenciaProveedor = referenciaProveedor;
        this.instruccion = instruccion;
        this.pagadaEn = pagadaEn;
        this.medio = medio;
        this.numeroOperacion = numeroOperacion;
        this.metodo = metodo;
        this.referenciaCip = referenciaCip;
        this.instruccionCip = instruccionCip;
        this.intentosYape = intentosYape;
        if (!venceEn.isAfter(creadaEn)) {
            throw new IllegalArgumentException("Una orden vence después de crearse");
        }
    }

    /** Una orden nueva, {@link EstadoOrden#PENDIENTE}, con la cuenta de cobro activa y el precio de la campaña. */
    public static OrdenPago nueva(UUID asistenteId, UUID campanaId, UUID eventoId, CuentaCobro cuenta, Dinero importe,
                                  String claveIdempotencia, DatosFiscales datosFiscales, Instant ahora,
                                  Duration vigencia) {
        if (!cuenta.activa()) {
            throw new IllegalStateException("No se cobra con una cuenta retirada: " + cuenta.alias());
        }
        return new OrdenPago(UUID.randomUUID(), CodigoOrden.nuevo(), asistenteId, campanaId, eventoId, cuenta.id(),
                cuenta.proveedor(), importe, claveIdempotencia, ahora, ahora.plus(vigencia), datosFiscales,
                EstadoOrden.PENDIENTE, null, null, null, null, null, null, null, null, 0);
    }

    /** La persona pidió pagar con un CIP: queda su número (para encontrar la orden cuando avise) y cómo pagarlo. */
    public void registrarCip(String cip, Instruccion nueva) {
        // La instrucción del enlace se conserva: la persona puede volver a elegir tarjeta.
        if (estado != EstadoOrden.PENDIENTE) {
            throw new IllegalStateException("Solo una orden pendiente recibe un CIP");
        }
        this.referenciaCip = Objects.requireNonNull(cip, "cip");
        this.instruccionCip = Objects.requireNonNull(nueva, "instruccion");
        this.metodo = MetodoPago.CIP;
    }

    /** Lo que guarda la base sobre el último intento de Yape (el código mismo nunca se guarda). */
    public OrdenPago conYape(String compra, String estado, Instant desde) {
        this.yapeCompra = compra;
        this.yapeEstado = estado;
        this.yapeDesde = desde;
        return this;
    }

    /** Hay un intento de Yape en curso (menos de 2 minutos) o uno incierto que nadie ha resuelto: no se admite otro. */
    public boolean yapeBloqueado(Instant ahora) {
        return "INCIERTO".equals(yapeEstado)
                || ("EN_CURSO".equals(yapeEstado) && yapeDesde != null && ahora.isBefore(yapeDesde.plusSeconds(120)));
    }

    /** Abre el intento: queda anotada la compra que se manda a la pasarela, para poder reversarla después. */
    public void abrirIntentoYape(String compra, Instant ahora) {
        this.yapeEstado = "EN_CURSO";
        this.yapeCompra = compra;
        this.yapeDesde = ahora;
    }

    /** El intento terminó sin cobrar (o ya cobró y la orden quedó pagada): deja de bloquear. */
    public void cerrarIntentoYape() {
        this.yapeEstado = null;
    }

    /** No se sabe si Yape cobró: hasta que alguien lo resuelva no se admite otro intento de Yape en esta orden. */
    public void marcarYapeIncierto() {
        this.yapeEstado = "INCIERTO";
    }

    /**
     * Una copia que representa OTRO cobro de la misma orden (el segundo pago de un pago duplicado), para devolverlo con el
     * mismo camino que cualquier devolución.
     */
    public OrdenPago comoCobro(String medioDelCobro, String operacion, Instant pagadaEnDelCobro, String compraYape) {
        OrdenPago copia = new OrdenPago(id, codigo, asistenteId, campanaId, eventoId, cuentaCobroId, proveedor, importe,
                claveIdempotencia, creadaEn, venceEn, datosFiscales, EstadoOrden.PAGADA, referenciaProveedor, instruccion,
                pagadaEnDelCobro, medioDelCobro, operacion, metodo, referenciaCip, instruccionCip, intentosYape);
        copia.yapeCompra = compraYape;
        return copia;
    }

    /** Cuenta un intento de código de Yape (el código mismo nunca se guarda). */
    public void contarIntentoYape() {
        if (estado != EstadoOrden.PENDIENTE) {
            throw new IllegalStateException("Solo una orden pendiente admite un intento de pago");
        }
        this.intentosYape++;
        this.metodo = MetodoPago.YAPE;
    }

    /**
     * La reserva del cupo se amplió (la persona eligió CIP, que vale más tiempo que el link): la orden vence con ella.
     * Nunca acorta. @return si cambió
     */
    public boolean ampliarPlazo(Instant nuevoVencimiento) {
        if (estado != EstadoOrden.PENDIENTE || !nuevoVencimiento.isAfter(venceEn)) {
            return false;
        }
        this.venceEn = nuevoVencimiento;
        return true;
    }

    /** Pendiente y todavía en plazo: se puede volver a mostrar su instrucción en vez de crear otra. */
    public boolean vigente(Instant ahora) {
        return estado == EstadoOrden.PENDIENTE && ahora.isBefore(venceEn);
    }

    /** Lo que devolvió la pasarela al crear el cobro: se guarda para no volver a pedirlo. */
    public void registrarCobro(String referencia, Instruccion nueva) {
        if (estado != EstadoOrden.PENDIENTE) {
            throw new IllegalStateException("Solo una orden pendiente recibe su instrucción de pago");
        }
        this.referenciaProveedor = Objects.requireNonNull(referencia, "referencia");
        this.instruccion = Objects.requireNonNull(nueva, "instruccion");
    }

    public ResultadoAviso aplicar(AvisoPago aviso) {
        return switch (aviso.tipo()) {
            case PAGADO -> pagar(aviso);
            case REEMBOLSADO -> pasarA(EstadoOrden.REEMBOLSADA, ResultadoAviso.REEMBOLSADA);
            case ANULADO -> pasarA(EstadoOrden.ANULADA, ResultadoAviso.ANULADA);
        };
    }

    /** Pasó el plazo sin pagar. @return si la orden cambió */
    public boolean vencer(Instant ahora) {
        if (estado != EstadoOrden.PENDIENTE || ahora.isBefore(venceEn)) {
            return false;
        }
        estado = EstadoOrden.VENCIDA;
        return true;
    }

    /**
     * La persona eligió otra oferta (specs/021): esta orden deja de estar viva. Queda {@code VENCIDA} y no anulada, así
     * un pago que ya hiciera con ese código todavía se reconoce. @return si la orden cambió
     */
    public boolean dejarDeEstarViva() {
        if (estado != EstadoOrden.PENDIENTE) {
            return false;
        }
        estado = EstadoOrden.VENCIDA;
        return true;
    }

    /**
     * El pago llegó pero ya no había cupo (specs/023): se devuelve y la orden queda {@code REEMBOLSADA}, sin entrada.
     * @return si la orden cambió
     */
    public boolean devolverPorFaltaDeCupo() {
        if (estado != EstadoOrden.PAGADA) {
            return false;
        }
        estado = EstadoOrden.REEMBOLSADA;
        return true;
    }

    private ResultadoAviso pagar(AvisoPago aviso) {
        if (estado == EstadoOrden.PAGADA) {
            return ResultadoAviso.YA_ESTABA;
        }
        if (!importe.equals(aviso.importe())) {
            return ResultadoAviso.MONTO_DISTINTO;
        }
        if (!estado.puedeIrA(EstadoOrden.PAGADA)) {
            return ResultadoAviso.TRANSICION_INVALIDA;
        }
        boolean tarde = estado == EstadoOrden.VENCIDA;
        estado = EstadoOrden.PAGADA;
        pagadaEn = aviso.ocurridoEn();
        medio = aviso.medio();
        numeroOperacion = aviso.numeroOperacion();
        return tarde ? ResultadoAviso.PAGADA_TARDE : ResultadoAviso.PAGADA;
    }

    private ResultadoAviso pasarA(EstadoOrden destino, ResultadoAviso siCambia) {
        if (estado == destino) {
            return ResultadoAviso.YA_ESTABA;
        }
        if (!estado.puedeIrA(destino)) {
            return ResultadoAviso.TRANSICION_INVALIDA;
        }
        estado = destino;
        return siCambia;
    }

    public UUID id() { return id; }
    public CodigoOrden codigo() { return codigo; }
    public UUID asistenteId() { return asistenteId; }
    public UUID campanaId() { return campanaId; }
    public UUID eventoId() { return eventoId; }
    public UUID cuentaCobroId() { return cuentaCobroId; }
    public String proveedor() { return proveedor; }
    public Dinero importe() { return importe; }
    public String claveIdempotencia() { return claveIdempotencia; }
    public Instant creadaEn() { return creadaEn; }
    public Instant venceEn() { return venceEn; }
    public DatosFiscales datosFiscales() { return datosFiscales; }
    public EstadoOrden estado() { return estado; }
    public String referenciaProveedor() { return referenciaProveedor; }
    public Instruccion instruccion() { return instruccion; }
    public Instant pagadaEn() { return pagadaEn; }
    public String medio() { return medio; }
    public String numeroOperacion() { return numeroOperacion; }
    public MetodoPago metodo() { return metodo; }
    public String referenciaCip() { return referenciaCip; }
    public Instruccion instruccionCip() { return instruccionCip; }
    public int intentosYape() { return intentosYape; }
    public String yapeCompra() { return yapeCompra; }
    public String yapeEstado() { return yapeEstado; }
    public Instant yapeDesde() { return yapeDesde; }
}
