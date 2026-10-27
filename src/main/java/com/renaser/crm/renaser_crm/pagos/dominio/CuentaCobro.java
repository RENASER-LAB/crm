package com.renaser.crm.renaser_crm.pagos.dominio;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * La cuenta de la empresa con la que se cobra en una pasarela. Hay una sola activa; al cambiarla, la anterior queda
 * con su fecha de fin y sigue recibiendo los avisos de las órdenes que se crearon con ella (historial).
 *
 * @param referenciaCredenciales el <b>nombre</b> del secreto con las credenciales de la pasarela (variable de entorno
 *                               o parámetro), nunca su valor: en la base no hay secretos
 * @param datosAbono             a qué cuenta bancaria deposita la pasarela, solo para mostrarlo (no se usa para cobrar)
 */
public record CuentaCobro(UUID id, String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                          Instant vigenteDesde, Instant vigenteHasta, Set<MetodoPago> metodos) {

    public CuentaCobro {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(proveedor, "proveedor");
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(referenciaCredenciales, "referenciaCredenciales");
        Objects.requireNonNull(vigenteDesde, "vigenteDesde");
        metodos = metodos == null || metodos.isEmpty() ? EnumSet.of(MetodoPago.TARJETA) : EnumSet.copyOf(metodos);
        if (alias.isBlank()) {
            throw new IllegalArgumentException("La cuenta necesita un nombre para reconocerla");
        }
    }

    public static CuentaCobro nueva(String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                                    Instant ahora) {
        return nueva(proveedor, alias, referenciaCredenciales, datosAbono, ahora, null);
    }

    /** @param metodos los que la pasarela tiene activados para este comercio; vacío = solo tarjeta */
    public static CuentaCobro nueva(String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                                    Instant ahora, Set<MetodoPago> metodos) {
        return new CuentaCobro(UUID.randomUUID(), proveedor, alias.strip(), referenciaCredenciales, datosAbono, ahora,
                null, metodos);
    }

    public boolean activa() {
        return vigenteHasta == null;
    }

    /** Deja de ser la activa desde {@code ahora}. */
    public CuentaCobro retirada(Instant ahora) {
        if (!activa()) {
            throw new IllegalStateException("La cuenta ya estaba retirada: " + alias);
        }
        return new CuentaCobro(id, proveedor, alias, referenciaCredenciales, datosAbono, vigenteDesde, ahora, metodos);
    }
}
