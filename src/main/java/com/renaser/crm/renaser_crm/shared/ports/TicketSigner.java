package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Firma y verificación del token del QR (Ed25519, formato de {@code contracts/ticket-format.md}).
 *
 * <p>Implementa y consume <b>P2</b> ({@code ticketing/}, {@code api/}). <b>P3</b> verifica el mismo
 * token en el navegador con la clave pública de {@code GET /api/checkin/clave-publica}.
 */
public interface TicketSigner {

    /**
     * Firma congelada en §2.4. Genera un {@code ticketId} nuevo; para conocerlo, decodifica el
     * token con {@link #verify(String)}.
     */
    String sign(UUID asistenteId, UUID diaEventoId, Instant exp);

    /**
     * Sobrecarga para cuando la fila de {@code ticket_checkin} ya tiene id asignado en Java.
     * No altera el contrato: mismo formato de token.
     */
    String sign(UUID ticketId, UUID asistenteId, UUID diaEventoId, Instant exp);

    /**
     * @return vacío si el token está mal formado o la firma no valida. <b>No</b> comprueba
     *         expiración ni invalidación: eso lo decide {@code ticketing/CheckinService}.
     */
    Optional<TicketClaims> verify(String token);

    /** Clave pública en base64, tal como la publica {@code GET /api/checkin/clave-publica}. */
    String publicKeyBase64();
}
