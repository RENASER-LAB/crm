package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Cuánto y cómo se cobra una campaña ({@code campanas} lo implementa; {@code pagos} lo lee). Así el núcleo de pagos
 * no toca las tablas de campañas.
 */
public interface CondicionesDeCobro {

    Optional<Cobro> de(UUID campanaId);

    /**
     * La campaña del evento que cobra con el CRM para quien llegó sin código de campaña: la única, o cualquiera si
     * todas ofrecen lo mismo (mismo precio y moneda). Con ofertas distintas, vacío: la persona elige.
     */
    Optional<Cobro> unicaQueCobraElCrm(UUID eventoId);

    /**
     * @param cobraElCrm {@code true} si cada persona recibe su propia orden (modo {@code CRM}); {@code false} si se paga
     *                   con un enlace de afuera
     */
    record Cobro(UUID campanaId, UUID eventoId, boolean dePago, boolean cobraElCrm, BigDecimal precio, String moneda) {
    }
}
