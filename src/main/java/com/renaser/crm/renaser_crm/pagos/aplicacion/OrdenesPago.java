package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;

/** Dónde viven las órdenes. Los casos de uso dependen de esto, no de JDBC (inversión de dependencias). */
public interface OrdenesPago {

    void insertar(OrdenPago orden);

    void actualizar(OrdenPago orden);

    /** La orden sin bloquearla (para saber su campaña antes de bloquear en el orden campaña, orden). */
    Optional<OrdenPago> porId(UUID id);

    /** Bloquea la fila hasta el fin de la transacción: dos avisos a la vez para la misma orden no se pisan. */
    Optional<OrdenPago> paraActualizar(UUID id);

    Optional<OrdenPago> porCodigo(String codigo);

    Optional<OrdenPago> porReferencia(String proveedor, String referencia);

    /** La pendiente de esa persona para esa campaña, si hay (como mucho una). */
    Optional<OrdenPago> pendienteDe(UUID asistenteId, UUID campanaId);

    /** Pendientes creadas en esa franja, para preguntarle a la pasarela por si se perdió un aviso. */
    List<OrdenPago> pendientesCreadasEntre(Instant desde, Instant hasta, int limite);

    /** Pendientes cuyo plazo ya pasó. */
    List<OrdenPago> vencidasSinMarcar(Instant ahora, int limite);

    boolean tienePagada(UUID asistenteId);

    /** Todas las órdenes de una persona, la más reciente primero (su historial de pagos). */
    List<OrdenPago> deAsistente(UUID asistenteId);
}
