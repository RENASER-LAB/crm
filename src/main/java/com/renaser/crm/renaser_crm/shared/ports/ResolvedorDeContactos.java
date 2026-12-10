package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * El teléfono de un contacto a partir del id público de la ficha (UUID v3 del teléfono, spec 040, FR-52: el teléfono no viaja en la URL).
 * Lo implementa {@code api} sin tocar {@code ContactosService} ni {@code IndiceContactos}; lo consumen {@code clientes}, {@code citas} y el historial.
 */
public interface ResolvedorDeContactos {

    /** El teléfono E.164 de quien tiene ese id público, aunque aún no esté en el índice de contactos (un cliente importado). */
    Optional<String> telefonoDe(UUID contactoId);

    /** El id público de un teléfono: el mismo que usa la ficha. */
    UUID idDe(String telefono);
}
