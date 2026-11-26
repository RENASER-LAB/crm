package com.renaser.crm.renaser_crm.escalamiento.aplicacion;

import com.renaser.crm.renaser_crm.escalamiento.dominio.ReglaDeEscalamiento;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Dónde vive la regla de una marca. El caso de uso depende de esto, no de SQL. */
public interface RepositorioDeEscalamiento {

    Optional<ReglaDeEscalamiento> leer(UUID marcaId);

    /** Reemplaza la regla y la lista completa en una sola operación. */
    void guardar(UUID marcaId, ReglaDeEscalamiento regla, String actor, Instant ahora);
}
