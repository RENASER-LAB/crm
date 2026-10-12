package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Lo que costó una llamada a la IA para el flyer: un texto o un fondo (specs/003, FR-031). Se
 * escribe una vez y no cambia.
 *
 * <p><b>Un costo desconocido es nulo, nunca 0.</b> Sin tarifa del modelo o sin los tokens, no hay
 * forma de saberlo, y un cero inventado es peor que un hueco: haría creer que la IA salió gratis.
 */
@Entity
@Immutable
@Table(name = "uso_ia")
public class UsoIa extends EntidadBase {

    public enum Tipo { TEXTO_FLYER, FONDO_FLYER }

    public static final String MONEDA = "USD";

    @Column(name = "campana_id", nullable = false)
    private UUID campanaId;

    /** La versión que salió de este uso, si es texto. */
    @Column(name = "version_id")
    private UUID versionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Tipo tipo;

    /** Sin el proveedor: {@code deepseek-flash}, la clave de su tarifa en {@code renaser.campanas.flyers.precios}. */
    @Column(nullable = false)
    private String modelo;

    /** Toda la entrada, incluida la que el proveedor sirvió de su caché. */
    @Column(name = "tokens_entrada")
    private Integer tokensEntrada;

    @Column(name = "tokens_entrada_cache")
    private Integer tokensEntradaCache;

    @Column(name = "tokens_salida")
    private Integer tokensSalida;

    @Column(precision = 12, scale = 6)
    private BigDecimal costo;

    @Column(nullable = false)
    private String moneda;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    protected UsoIa() {
    }

    public UsoIa(UUID id, UUID campanaId, UUID versionId, Tipo tipo, String modelo, Integer tokensEntrada,
                 Integer tokensEntradaCache, Integer tokensSalida, BigDecimal costo, Instant ahora) {
        super(id);
        if (modelo == null || modelo.isBlank()) {
            throw new IllegalArgumentException("El uso de IA necesita el modelo");
        }
        noNegativo("tokensEntrada", tokensEntrada);
        noNegativo("tokensEntradaCache", tokensEntradaCache);
        noNegativo("tokensSalida", tokensSalida);
        if (tokensEntradaCache != null && tokensEntrada != null && tokensEntradaCache > tokensEntrada) {
            throw new IllegalArgumentException("La entrada en caché no puede ser mayor que toda la entrada");
        }
        if (costo != null && costo.signum() < 0) {
            throw new IllegalArgumentException("El costo no puede ser negativo");
        }
        this.campanaId = Objects.requireNonNull(campanaId, "campanaId");
        this.versionId = versionId;
        this.tipo = Objects.requireNonNull(tipo, "tipo");
        this.modelo = modelo.strip();
        this.tokensEntrada = tokensEntrada;
        this.tokensEntradaCache = tokensEntradaCache;
        this.tokensSalida = tokensSalida;
        this.costo = costo;
        this.moneda = MONEDA;
        this.creadoEn = Objects.requireNonNull(ahora, "ahora");
    }

    private static void noNegativo(String campo, Integer valor) {
        if (valor != null && valor < 0) {
            throw new IllegalArgumentException(campo + " no puede ser negativo");
        }
    }

    public UUID getCampanaId() { return campanaId; }
    public UUID getVersionId() { return versionId; }
    public Tipo getTipo() { return tipo; }
    public String getModelo() { return modelo; }
    public Integer getTokensEntrada() { return tokensEntrada; }
    public Integer getTokensEntradaCache() { return tokensEntradaCache; }
    public Integer getTokensSalida() { return tokensSalida; }
    /** {@code null} si no se conoce. */
    public BigDecimal getCosto() { return costo; }
    public String getMoneda() { return moneda; }
    public Instant getCreadoEn() { return creadoEn; }
}
