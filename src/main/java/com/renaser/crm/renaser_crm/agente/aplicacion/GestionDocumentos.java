package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo;
import com.renaser.crm.renaser_crm.agente.dominio.VersionDeDocumento;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.text.Normalizer;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los documentos del segundo cerebro de una marca (spec 041, C-03, FR-10 y FR-12): alta, edición, activar y desactivar. Cada cambio sube
 * {@code revision}. No hay borrado físico: desactivar lo saca del bot y se puede volver a activar. Hasta 200 activos por marca. Cada guardado
 * conserva su versión (spec 043, FR-24): volver a la versión N crea una revisión nueva copia de la N y no borra ninguna.
 */
@Service
public class GestionDocumentos {

    /** Lo que el equipo escribe de un documento. {@code siempre} y {@code activo} nulos = no cambian (false y true al crear). */
    public record Datos(Tipo tipo, String titulo, String texto, List<String> palabras, Boolean siempre, Boolean activo) {
    }

    private final RepositorioDeDocumentos repositorio;
    private final ConsultaDeMarcas marcas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionDocumentos(RepositorioDeDocumentos repositorio, ConsultaDeMarcas marcas, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<DocumentoDelCerebro> listar(UUID marcaId, Tipo tipo, Boolean activo, String q) {
        existente(marcaId);
        String buscado = normalizar(q);
        return repositorio.deLaMarca(marcaId, tipo, activo).stream().filter(d -> buscado.isEmpty()
                || normalizar(d.titulo()).contains(buscado) || normalizar(d.texto()).contains(buscado)
                || d.palabras().stream().anyMatch(p -> normalizar(p).contains(buscado))).toList();
    }

    @Transactional
    public DocumentoDelCerebro crear(UUID marcaId, Datos datos, String actor) {
        activa(marcaId);
        Datos v = validar(datos);
        boolean activo = datos.activo() == null || datos.activo();
        if (activo) exigirCupo(marcaId);
        var ahora = reloj.instant();
        var nuevo = new DocumentoDelCerebro(Uuid7.nuevo(), marcaId, v.tipo(), v.titulo(), v.texto(), v.palabras(),
                Boolean.TRUE.equals(datos.siempre()), activo, 1, ahora, ahora);
        repositorio.insertar(nuevo);
        repositorio.insertarVersion(version(nuevo, null, actor));
        auditoria.registrar(actor, Acciones.AGENTE_DOCUMENTO_CREADO, "conocimiento_doc", nuevo.id(), null,
                "marca=" + marcaId + "; tipo=" + nuevo.tipo() + "; titulo=" + nuevo.titulo());
        return nuevo;
    }

    public DocumentoDelCerebro editar(UUID marcaId, UUID id, Datos datos, String actor) {
        return editar(marcaId, id, datos, null, actor);
    }

    /** @param revisionBase la revisión que se estaba viendo; si ya no es la vigente, 409 {@code revision_obsoleta}. Nulo = no se compara. */
    @Transactional
    public DocumentoDelCerebro editar(UUID marcaId, UUID id, Datos datos, Integer revisionBase, String actor) {
        activa(marcaId);
        DocumentoDelCerebro actual = deLaMarca(marcaId, id);
        conservarLoAnterior(actual);
        if (revisionBase != null && revisionBase != actual.revision()) {
            throw new RechazoConCodigoException(409, "revision_obsoleta", "Otra persona cambió este documento antes que tú. Ábrelo de nuevo.");
        }
        Datos v = validar(datos);
        boolean activo = datos.activo() == null ? actual.activo() : datos.activo();
        if (activo && !actual.activo()) exigirCupo(marcaId);
        var editado = new DocumentoDelCerebro(id, marcaId, v.tipo(), v.titulo(), v.texto(), v.palabras(),
                datos.siempre() == null ? actual.siempre() : datos.siempre(), activo, actual.revision() + 1, actual.creadaEn(), reloj.instant());
        repositorio.actualizar(editado);
        repositorio.insertarVersion(version(editado, null, actor));
        auditoria.registrar(actor, Acciones.AGENTE_DOCUMENTO_ACTUALIZADO, "conocimiento_doc", id, null,
                "marca=" + marcaId + "; titulo=" + editado.titulo() + "; revision=" + editado.revision());
        return editado;
    }

    @Transactional
    public DocumentoDelCerebro desactivar(UUID marcaId, UUID id, String actor) {
        activa(marcaId);
        DocumentoDelCerebro actual = deLaMarca(marcaId, id);
        if (!actual.activo()) return actual;
        conservarLoAnterior(actual);
        var editado = new DocumentoDelCerebro(id, marcaId, actual.tipo(), actual.titulo(), actual.texto(), actual.palabras(), actual.siempre(),
                false, actual.revision() + 1, actual.creadaEn(), reloj.instant());
        repositorio.actualizar(editado);
        repositorio.insertarVersion(version(editado, null, actor));
        auditoria.registrar(actor, Acciones.AGENTE_DOCUMENTO_DESACTIVADO, "conocimiento_doc", id, null, "marca=" + marcaId + "; titulo=" + actual.titulo());
        return editado;
    }

    /** Las versiones de un documento, de la más nueva a la más vieja. */
    @Transactional(readOnly = true)
    public List<VersionDeDocumento> versiones(UUID marcaId, UUID id) {
        existente(marcaId);
        deLaMarca(marcaId, id);
        return repositorio.versiones(id);
    }

    /** Vuelve a la versión {@code n}: crea una revisión nueva con su mismo contenido. No borra nada. */
    @Transactional
    public DocumentoDelCerebro restaurar(UUID marcaId, UUID id, int n, String actor) {
        activa(marcaId);
        DocumentoDelCerebro actual = deLaMarca(marcaId, id);
        VersionDeDocumento origen = repositorio.version(id, n)
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa versión no existe en el documento."));
        conservarLoAnterior(actual);
        if (origen.activo() && !actual.activo()) exigirCupo(marcaId);
        var editado = new DocumentoDelCerebro(id, marcaId, actual.tipo(), origen.titulo(), origen.texto(), origen.palabras(), origen.siempre(),
                origen.activo(), actual.revision() + 1, actual.creadaEn(), reloj.instant());
        repositorio.actualizar(editado);
        repositorio.insertarVersion(version(editado, n, actor));
        auditoria.registrar(actor, Acciones.AGENTE_DOCUMENTO_RESTAURADO, "conocimiento_doc", id, null,
                "marca=" + marcaId + "; revision=" + editado.revision() + "; restauradaDe=" + n);
        return editado;
    }

    // ------------------------------------------------------------------ reglas

    private VersionDeDocumento version(DocumentoDelCerebro d, Integer restauradaDe, String actor) {
        return new VersionDeDocumento(Uuid7.nuevo(), d.id(), d.revision(), d.titulo(), d.texto(), d.palabras(), d.siempre(), d.activo(), restauradaDe,
                actor, reloj.instant());
    }

    /** Un documento de antes del historial guarda su estado actual como versión antes del primer cambio: lo anterior nunca se pierde. */
    private void conservarLoAnterior(DocumentoDelCerebro actual) {
        if (repositorio.version(actual.id(), actual.revision()).isEmpty()) {
            repositorio.insertarVersion(version(actual, null, "SISTEMA"));
        }
    }

    private void exigirCupo(UUID marcaId) {
        if (repositorio.activos(marcaId) >= DocumentoDelCerebro.ACTIVOS_MAXIMO) {
            throw new RechazoConCodigoException(422, "documentos_tope",
                    "Una marca tiene hasta " + DocumentoDelCerebro.ACTIVOS_MAXIMO + " documentos activos: desactiva alguno antes.");
        }
    }

    private Datos validar(Datos d) {
        if (d.tipo() == null) throw invalido("El tipo es CEREBRO u OBJECION.");
        String titulo = d.titulo() == null ? "" : d.titulo().strip();
        if (titulo.isEmpty() || titulo.codePointCount(0, titulo.length()) > DocumentoDelCerebro.TITULO_MAXIMO) {
            throw invalido("El título es obligatorio y tiene hasta " + DocumentoDelCerebro.TITULO_MAXIMO + " caracteres.");
        }
        String texto = d.texto() == null ? "" : d.texto().strip();
        if (texto.isEmpty() || texto.codePointCount(0, texto.length()) > DocumentoDelCerebro.TEXTO_MAXIMO) {
            throw invalido("El texto es obligatorio y tiene hasta " + DocumentoDelCerebro.TEXTO_MAXIMO + " caracteres.");
        }
        List<String> palabras = DocumentoDelCerebro.limpiar(d.palabras());
        if (palabras.size() > DocumentoDelCerebro.PALABRAS_MAXIMO) {
            throw invalido("Un documento lleva hasta " + DocumentoDelCerebro.PALABRAS_MAXIMO + " palabras clave.");
        }
        for (String p : palabras) {
            int largo = p.codePointCount(0, p.length());
            if (largo < DocumentoDelCerebro.PALABRA_MINIMA || largo > DocumentoDelCerebro.PALABRA_MAXIMA) {
                throw invalido("Cada palabra clave tiene de " + DocumentoDelCerebro.PALABRA_MINIMA + " a " + DocumentoDelCerebro.PALABRA_MAXIMA
                        + " caracteres: revisa «" + p + "».");
            }
        }
        return new Datos(d.tipo(), titulo, texto, palabras, d.siempre(), d.activo());
    }

    private static String normalizar(String t) {
        if (t == null) return "";
        return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).strip();
    }

    private ConsultaDeMarcas.Datos existente(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private void activa(UUID marcaId) {
        if (existente(marcaId).archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar sus documentos.");
        }
    }

    private DocumentoDelCerebro deLaMarca(UUID marcaId, UUID id) {
        return repositorio.documento(id).filter(d -> d.marcaId().equals(marcaId))
                .orElseThrow(() -> new RecursoNoEncontradoException("Ese documento no existe en la marca."));
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(422, "documento_invalido", mensaje);
    }
}
