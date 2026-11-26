package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Las capturas de pago que las personas mandan al bot (spec 042, R22): el bot las guarda y el CRM, que es quien sabe de órdenes y cupos, decide.
 * El bot no valida nada por su cuenta: solo registra lo que el CRM le dice con {@link #resolver}. Lo implementa {@code conversationclient}.
 */
public interface CapturasDelBot {

    /** {@code SIN_CUPO}: el pago se validó pero ya no hay cupo; se devuelve y el pase sigue con una persona (el bot le avisa de la devolución). */
    enum Estado { PENDIENTE, VALIDADA, RECHAZADA, SIN_CUPO }

    /** @param asistenteId la persona que la mandó (el {@code registro_id} del bot); @param conImagen {@code false}: se guardó sin imagen */
    record Captura(UUID id, UUID asistenteId, UUID campanaId, Estado estado, Instant creadaEn, boolean conImagen) {
    }

    record Archivo(byte[] bytes, String tipo) {
    }

    /** Las pendientes, la más antigua primero. */
    List<Captura> pendientes();

    Optional<Captura> obtener(UUID id);

    /** La imagen o el PDF; vacío si no hay (se guardó sin imagen, ya se resolvió o venció su retención). */
    Optional<Archivo> archivo(UUID id);

    /**
     * Cierra la captura. Repetir con la misma {@code clave} no hace nada nuevo.
     *
     * @param por quién resolvió (nombre corto de la consola); @param nota el motivo, si es un rechazo
     */
    void resolver(UUID id, Estado estado, String por, String nota, String clave);
}
