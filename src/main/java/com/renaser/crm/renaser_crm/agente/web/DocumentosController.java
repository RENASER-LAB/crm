package com.renaser.crm.renaser_crm.agente.web;

import com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos;
import com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos.Datos;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Los documentos del segundo cerebro de una marca para la consola (spec 041, C-03, FR-67). Bajo {@code /api/admin}. */
@RestController
@RequestMapping("/api/admin/marcas/{marcaId}/documentos")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class DocumentosController {

    private static final String ACTOR = "CONSOLA";

    private final GestionDocumentos documentos;

    public DocumentosController(GestionDocumentos documentos) {
        this.documentos = documentos;
    }

    public record DocumentoRequest(String tipo, String titulo, String texto, List<String> palabras, Boolean siempre, Boolean activo,
                                   Integer revision) {
        Datos aDatos() {
            Tipo t;
            try {
                t = tipo == null ? null : Tipo.valueOf(tipo.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new RechazoConCodigoException(422, "documento_invalido", "El tipo es CEREBRO u OBJECION.");
            }
            return new Datos(t, titulo, texto, palabras, siempre, activo);
        }
    }

    public record DocumentoResponse(UUID id, UUID marcaId, String tipo, String titulo, String texto, List<String> palabras, boolean siempre,
                                    boolean activo, int revision, Instant creadaEn, Instant actualizadaEn) {
        static DocumentoResponse de(DocumentoDelCerebro d) {
            return new DocumentoResponse(d.id(), d.marcaId(), d.tipo().name(), d.titulo(), d.texto(), d.palabras(), d.siempre(), d.activo(),
                    d.revision(), d.creadaEn(), d.actualizadaEn());
        }
    }

    public record ListaResponse(List<DocumentoResponse> items, int total) {
    }

    @GetMapping
    public ListaResponse listar(@PathVariable UUID marcaId, @RequestParam(required = false) String tipo,
                                @RequestParam(required = false) String estado, @RequestParam(required = false) String q) {
        Tipo t = null;
        if (tipo != null && !tipo.isBlank()) {
            try {
                t = Tipo.valueOf(tipo.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new RechazoConCodigoException(422, "documento_invalido", "El tipo es CEREBRO u OBJECION.");
            }
        }
        Boolean activo = estado == null || estado.isBlank() ? null : switch (estado.strip().toUpperCase(Locale.ROOT)) {
            case "ACTIVO" -> Boolean.TRUE;
            case "INACTIVO" -> Boolean.FALSE;
            default -> throw new RechazoConCodigoException(422, "documento_invalido", "El estado es ACTIVO o INACTIVO.");
        };
        var lista = documentos.listar(marcaId, t, activo, q).stream().map(DocumentoResponse::de).toList();
        return new ListaResponse(lista, lista.size());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentoResponse crear(@PathVariable UUID marcaId, @RequestHeader(value = "Idempotency-Key", required = false) String clave,
                                   @RequestBody DocumentoRequest c) {
        return DocumentoResponse.de(documentos.crear(marcaId, c.aDatos(), ACTOR));
    }

    @PutMapping("/{doc}")
    public DocumentoResponse editar(@PathVariable UUID marcaId, @PathVariable UUID doc, @RequestBody DocumentoRequest c) {
        return DocumentoResponse.de(documentos.editar(marcaId, doc, c.aDatos(), c.revision(), ACTOR));
    }

    public record VersionResponse(int version, String titulo, String texto, List<String> palabras, boolean siempre, boolean activo,
                                  @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS) Integer restauradaDe,
                                  String creadaPor, Instant creadaEn) {
    }

    public record VersionesResponse(List<VersionResponse> items) {
    }

    /** El historial del documento (spec 043, FR-24), de la versión más nueva a la más vieja. */
    @GetMapping("/{doc}/versiones")
    public VersionesResponse versiones(@PathVariable UUID marcaId, @PathVariable UUID doc) {
        return new VersionesResponse(documentos.versiones(marcaId, doc).stream().map(v -> new VersionResponse(v.version(), v.titulo(), v.texto(),
                v.palabras(), v.siempre(), v.activo(), v.restauradaDe(), v.creadaPor(), v.creadaEn())).toList());
    }

    /** Vuelve a la versión n: crea una revisión nueva copia de la n; no borra nada. */
    @PostMapping("/{doc}/versiones/{n}/restaurar")
    public DocumentoResponse restaurar(@PathVariable UUID marcaId, @PathVariable UUID doc, @PathVariable int n) {
        return DocumentoResponse.de(documentos.restaurar(marcaId, doc, n, ACTOR));
    }

    @DeleteMapping("/{doc}")
    public DocumentoResponse desactivar(@PathVariable UUID marcaId, @PathVariable UUID doc) {
        return DocumentoResponse.de(documentos.desactivar(marcaId, doc, ACTOR));
    }
}
