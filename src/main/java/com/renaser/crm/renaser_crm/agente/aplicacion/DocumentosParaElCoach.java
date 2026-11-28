package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro;
import com.renaser.crm.renaser_crm.shared.ports.DocumentosDelAgente;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** El coach crea, edita y restaura documentos con {@link GestionDocumentos} y su historial (spec 043, FR-24): no hay otro camino. */
@Service
class DocumentosParaElCoach implements DocumentosDelAgente {

    private final GestionDocumentos documentos;
    private final RepositorioDeDocumentos repositorio;

    DocumentosParaElCoach(GestionDocumentos documentos, RepositorioDeDocumentos repositorio) {
        this.documentos = documentos;
        this.repositorio = repositorio;
    }

    private static Doc de(DocumentoDelCerebro d) {
        return new Doc(d.id(), d.tipo().name(), d.titulo(), d.texto(), d.revision(), d.activo());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Doc> activos(UUID marcaId) {
        return repositorio.deLaMarca(marcaId, null, true).stream().limit(20).map(DocumentosParaElCoach::de).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Doc> ver(UUID marcaId, UUID docId) {
        return repositorio.documento(docId).filter(d -> d.marcaId().equals(marcaId)).map(DocumentosParaElCoach::de);
    }

    @Override
    @Transactional
    public Doc crear(UUID marcaId, String titulo, String texto, String actor) {
        return de(documentos.crear(marcaId, new GestionDocumentos.Datos(DocumentoDelCerebro.Tipo.CEREBRO, titulo, texto, List.of(), null, null), actor));
    }

    @Override
    @Transactional
    public Doc editar(UUID marcaId, UUID docId, int revisionBase, String titulo, String texto, String actor) {
        var actual = repositorio.documento(docId).filter(d -> d.marcaId().equals(marcaId))
                .orElseThrow(() -> new com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException("Ese documento no existe en la marca."));
        return de(documentos.editar(marcaId, docId, new GestionDocumentos.Datos(actual.tipo(), titulo, texto, actual.palabras(), null, null),
                revisionBase, actor));
    }

    @Override
    @Transactional
    public Doc restaurar(UUID marcaId, UUID docId, int n, String actor) {
        return de(documentos.restaurar(marcaId, docId, n, actor));
    }

    @Override
    @Transactional
    public Doc desactivar(UUID marcaId, UUID docId, String actor) {
        return de(documentos.desactivar(marcaId, docId, actor));
    }
}
