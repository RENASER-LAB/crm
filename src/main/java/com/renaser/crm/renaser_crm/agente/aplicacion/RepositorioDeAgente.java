package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.agente.dominio.VersionDelAgente;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de la base. Lo implementa {@code infraestructura.AgenteJdbc}. */
public interface RepositorioDeAgente {

    /** La versión vigente de la marca; vacío si no tiene agente. */
    Optional<Integer> versionVigente(UUID marcaId);

    Optional<VersionDelAgente> version(UUID marcaId, int version);

    /** De la más nueva a la más vieja, con su texto (la lista es corta). */
    List<VersionDelAgente> versiones(UUID marcaId);

    /** Inserta la versión y la deja como vigente de la marca. Una versión repetida lanza la excepción de clave duplicada de Spring. */
    void insertarVersion(VersionDelAgente version);
}
