package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/** Los documentos del segundo cerebro vistos desde el coach (spec 043, C-06). Lo implementa {@code agente} sobre {@code GestionDocumentos}. */
public interface DocumentosDelAgente {

    record Doc(UUID id, String tipo, String titulo, String texto, int revision, boolean activo) {
    }

    /** Los documentos activos de la marca (hasta 20, los de título más corto primero no importa: orden alfabético), para dárselos al redactor. */
    java.util.List<Doc> activos(UUID marcaId);

    Optional<Doc> ver(UUID marcaId, UUID docId);

    /** Un documento nuevo de tipo {@code CEREBRO}, activo, en la revisión 1. */
    Doc crear(UUID marcaId, String titulo, String texto, String actor);

    /** Cambia título y texto y conserva lo demás. 409 {@code revision_obsoleta} si la revisión ya no es {@code revisionBase}. */
    Doc editar(UUID marcaId, UUID docId, int revisionBase, String titulo, String texto, String actor);

    /** Vuelve a la revisión {@code n}: crea una revisión nueva copia de la n. */
    Doc restaurar(UUID marcaId, UUID docId, int n, String actor);

    /** Lo saca del bot sin borrarlo (así se deshace un documento que el coach creó). */
    Doc desactivar(UUID marcaId, UUID docId, String actor);
}
