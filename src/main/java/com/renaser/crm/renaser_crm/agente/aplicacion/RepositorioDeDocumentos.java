package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro;
import com.renaser.crm.renaser_crm.agente.dominio.VersionDeDocumento;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de {@code conocimiento_doc}. Lo implementa {@code infraestructura.DocumentosJdbc}. */
public interface RepositorioDeDocumentos {

    /** Todos los de la marca (la lista es corta: el texto y la paginación se filtran en memoria). */
    List<DocumentoDelCerebro> deLaMarca(UUID marcaId, DocumentoDelCerebro.Tipo tipo, Boolean activo);

    Optional<DocumentoDelCerebro> documento(UUID id);

    long activos(UUID marcaId);

    void insertar(DocumentoDelCerebro documento);

    void actualizar(DocumentoDelCerebro documento);

    /** Historial de un documento (spec 043, FR-24), de la versión más nueva a la más vieja. */
    List<VersionDeDocumento> versiones(UUID docId);

    Optional<VersionDeDocumento> version(UUID docId, int version);

    /** Una versión repetida lanza la excepción de clave duplicada de Spring. */
    void insertarVersion(VersionDeDocumento version);
}
