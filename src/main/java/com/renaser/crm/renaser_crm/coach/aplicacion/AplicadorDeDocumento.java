package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.TipoDeCambio;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.DocumentosDelAgente;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Documento del segundo cerebro: crear (sin objetivo) o editar (con el id del documento y su revisión base, con el historial del FR-24). Revertir
 * restaura la revisión previa; un documento que el cambio creó se desactiva (no se borra).
 */
@Component
class AplicadorDeDocumento implements AplicadorDeCambio {

    private final DocumentosDelAgente documentos;

    AplicadorDeDocumento(DocumentosDelAgente documentos) {
        this.documentos = documentos;
    }

    @Override
    public TipoDeCambio tipo() {
        return TipoDeCambio.DOCUMENTO_DEL_CEREBRO;
    }

    @Override
    public Aplicado aplicar(UUID marcaId, Cambio c, String actor) {
        if (c.objetivo() == null || c.objetivo().isBlank()) {
            var nuevo = documentos.crear(marcaId, c.titulo(), c.despues(), actor);
            return new Aplicado(nuevo.revision(), null, nuevo.id().toString());
        }
        UUID id = UUID.fromString(c.objetivo());
        var actual = documentos.ver(marcaId, id).orElseThrow(() -> new RecursoNoEncontradoException("Ese documento ya no existe en la marca."));
        if (c.versionBase() == null || actual.revision() != c.versionBase()) {
            throw new RechazoConCodigoException(409, "revision_obsoleta", "El documento cambió después de generar el informe: pide uno nuevo.");
        }
        var editado = documentos.editar(marcaId, id, c.versionBase(), c.titulo(), c.despues(), actor);
        return new Aplicado(editado.revision(), c.versionBase(), null);
    }

    @Override
    public java.util.Optional<Integer> versionVigente(UUID marcaId, Cambio c) {
        return documentos.ver(marcaId, UUID.fromString(c.objetivo())).map(DocumentosDelAgente.Doc::revision);
    }

    @Override
    public void revertir(UUID marcaId, Cambio c, String actor) {
        UUID id = UUID.fromString(c.objetivo());
        if (c.versionPrevia() == null) documentos.desactivar(marcaId, id, actor);
        else documentos.restaurar(marcaId, id, c.versionPrevia(), actor);
    }
}
