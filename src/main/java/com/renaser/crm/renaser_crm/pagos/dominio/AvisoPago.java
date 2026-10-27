package com.renaser.crm.renaser_crm.pagos.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Lo que dice una pasarela sobre un cobro, ya traducido por su adaptador a un formato propio. El núcleo nunca
 * ve el JSON de una pasarela: cada adaptador lo convierte en esto.
 *
 * @param idAviso         identificador del aviso en la pasarela: dos avisos con el mismo id son el mismo
 * @param codigoOrden     nuestro código, si la pasarela lo devuelve; si no, se busca por {@code referenciaProveedor}
 * @param numeroOperacion el de la operación bancaria o de la billetera, para el respaldo y la boleta
 */
public record AvisoPago(String idAviso, String referenciaProveedor, String codigoOrden, Tipo tipo, Dinero importe,
                        String medio, String numeroOperacion, Instant ocurridoEn) {

    public enum Tipo { PAGADO, REEMBOLSADO, ANULADO }

    public AvisoPago {
        Objects.requireNonNull(idAviso, "idAviso");
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(ocurridoEn, "ocurridoEn");
        if (tipo == Tipo.PAGADO) {
            Objects.requireNonNull(importe, "un pago trae su importe");
        }
        if (referenciaProveedor == null && codigoOrden == null) {
            throw new IllegalArgumentException("El aviso no dice a qué orden corresponde");
        }
    }
}
