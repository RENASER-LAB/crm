package com.renaser.crm.renaser_crm.material.aplicacion;

import com.renaser.crm.renaser_crm.material.aplicacion.RepositorioDeMaterial.Ajustes;
import com.renaser.crm.renaser_crm.material.dominio.CoincidenciaDePalabras;
import com.renaser.crm.renaser_crm.material.dominio.Material;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
import com.renaser.crm.renaser_crm.shared.ArchivosPermitidos;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La biblioteca de material de una marca (spec 040, C6, FR-01 a FR-06): alta, edición, reemplazo del archivo, activar y desactivar, y la
 * lista con filtros. El archivo se guarda <b>primero</b> en el almacén con una clave nueva (molde: {@code LogoDeMarca}): si el almacén
 * falla (502) la base no se toca, y reemplazar un archivo deja el anterior. No hay borrado físico.
 */
@Service
public class GestionMaterial {

    public static final int TAMANO_PAGINA = 20;

    /** Lo que el equipo escribe de una pieza. {@code enlaceUrl} solo en un {@code ENLACE}. */
    public record Datos(String nombre, String descripcion, List<String> palabras, String enlaceUrl) {
    }

    /** El archivo que llegó en la subida. */
    public record Subida(String nombre, String contentType, byte[] contenido) {
    }

    public record Pagina(List<Material> items, int pagina, int tamano, long total) {
    }

    /** Lo que se devuelve al ver la vista previa. */
    public record Archivo(byte[] contenido, String mime, String nombre) {
    }

    private final RepositorioDeMaterial repositorio;
    private final ConsultaDeMarcas marcas;
    private final AlmacenDeArchivos almacen;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionMaterial(RepositorioDeMaterial repositorio, ConsultaDeMarcas marcas, AlmacenDeArchivos almacen,
                           AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.almacen = almacen;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public Pagina listar(UUID marcaId, TipoDeMaterial tipo, Boolean activo, String q, int pagina) {
        existente(marcaId);
        String buscado = CoincidenciaDePalabras.normalizar(q);
        List<Material> todas = repositorio.deLaMarca(marcaId, tipo, activo).stream()
                .filter(m -> buscado.isEmpty() || contiene(m, buscado)).toList();
        int desde = Math.min(Math.max(pagina, 0) * TAMANO_PAGINA, todas.size());
        List<Material> items = todas.subList(desde, Math.min(desde + TAMANO_PAGINA, todas.size()));
        return new Pagina(items, Math.max(pagina, 0), TAMANO_PAGINA, todas.size());
    }

    private static boolean contiene(Material m, String buscado) {
        return CoincidenciaDePalabras.normalizar(m.nombre()).contains(buscado)
                || CoincidenciaDePalabras.normalizar(m.descripcion()).contains(buscado)
                || m.palabras().stream().anyMatch(p -> CoincidenciaDePalabras.normalizar(p).contains(buscado));
    }

    @Transactional
    public Material crear(UUID marcaId, TipoDeMaterial tipo, Datos datos, Subida archivo, String actor) {
        activa(marcaId);
        Validado v = validar(tipo, datos);
        Material.Archivo guardado = null;
        if (tipo.tieneArchivo()) {
            guardado = guardarArchivo(marcaId, tipo, archivo);
        } else if (archivo != null && archivo.contenido() != null && archivo.contenido().length > 0) {
            throw invalido("Un enlace no lleva archivo.");
        }
        var ahora = reloj.instant();
        Material nueva = new Material(Uuid7.nuevo(), marcaId, tipo, v.nombre(), v.descripcion(), v.palabras(), guardado,
                tipo.tieneArchivo() ? null : v.enlace(), true, ahora, ahora);
        repositorio.insertar(nueva);
        auditoria.registrar(actor, Acciones.MATERIAL_CREADO, "material", nueva.id(), null,
                "marca=" + marcaId + "; tipo=" + tipo + "; nombre=" + nueva.nombre());
        return nueva;
    }

    @Transactional
    public Material editar(UUID marcaId, UUID id, Datos datos, Subida archivo, String actor) {
        activa(marcaId);
        Material actual = deLaMarca(marcaId, id);
        Validado v = validar(actual.tipo(), datos);
        Material.Archivo nuevoArchivo = actual.archivo();
        boolean cambiaArchivo = archivo != null && archivo.contenido() != null && archivo.contenido().length > 0;
        if (cambiaArchivo) {
            if (!actual.tipo().tieneArchivo()) throw invalido("Un enlace no lleva archivo.");
            nuevoArchivo = guardarArchivo(marcaId, actual.tipo(), archivo);
        }
        Material editada = new Material(id, marcaId, actual.tipo(), v.nombre(), v.descripcion(), v.palabras(), nuevoArchivo,
                actual.tipo().tieneArchivo() ? null : v.enlace(), actual.activo(), actual.creadaEn(), reloj.instant());
        repositorio.actualizar(editada);
        auditoria.registrar(actor, Acciones.MATERIAL_ACTUALIZADO, "material", id, null, "marca=" + marcaId + "; nombre=" + editada.nombre());
        if (cambiaArchivo) {
            auditoria.registrar(actor, Acciones.MATERIAL_ARCHIVO_CAMBIADO, "material", id, null,
                    "marca=" + marcaId + "; mime=" + nuevoArchivo.mime() + "; bytes=" + nuevoArchivo.bytes());
        }
        return editada;
    }

    @Transactional
    public Material desactivar(UUID marcaId, UUID id, String actor) {
        return cambiarActivo(marcaId, id, false, Acciones.MATERIAL_DESACTIVADO, actor);
    }

    @Transactional
    public Material activar(UUID marcaId, UUID id, String actor) {
        return cambiarActivo(marcaId, id, true, Acciones.MATERIAL_ACTIVADO, actor);
    }

    private Material cambiarActivo(UUID marcaId, UUID id, boolean activo, String accion, String actor) {
        activa(marcaId);
        Material m = deLaMarca(marcaId, id);
        if (m.activo() != activo) {
            repositorio.cambiarActivo(id, activo, reloj.instant());
            auditoria.registrar(actor, accion, "material", id, null, "marca=" + marcaId + "; nombre=" + m.nombre());
        }
        return repositorio.material(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Material detalle(UUID marcaId, UUID id) {
        existente(marcaId);
        return deLaMarca(marcaId, id);
    }

    @Transactional(readOnly = true)
    public Archivo leerArchivo(UUID marcaId, UUID id) {
        Material m = detalle(marcaId, id);
        if (m.archivo() == null) throw new RecursoNoEncontradoException("Esa pieza no tiene archivo.");
        return new Archivo(almacen.leer(m.archivo().clave()), m.archivo().mime(), m.archivo().nombre());
    }

    // ------------------------------------------------------------------ reglas

    private record Validado(String nombre, String descripcion, List<String> palabras, String enlace) {
    }

    private Validado validar(TipoDeMaterial tipo, Datos d) {
        String nombre = d.nombre() == null ? "" : d.nombre().strip();
        if (nombre.isEmpty() || nombre.codePointCount(0, nombre.length()) > Material.NOMBRE_MAXIMO) {
            throw rechazo("El nombre es obligatorio y tiene hasta " + Material.NOMBRE_MAXIMO + " caracteres.");
        }
        String descripcion = d.descripcion() == null || d.descripcion().isBlank() ? null : d.descripcion().strip();
        if (descripcion != null && descripcion.codePointCount(0, descripcion.length()) > Material.DESCRIPCION_MAXIMA) {
            throw rechazo("La descripción tiene hasta " + Material.DESCRIPCION_MAXIMA + " caracteres.");
        }
        List<String> palabras = CoincidenciaDePalabras.limpiar(d.palabras());
        if (palabras.size() > Material.PALABRAS_MAXIMO) {
            throw rechazo("Una pieza lleva hasta " + Material.PALABRAS_MAXIMO + " palabras clave.");
        }
        for (String p : palabras) {
            int largo = p.codePointCount(0, p.length());
            if (largo < Material.PALABRA_MINIMA || largo > Material.PALABRA_MAXIMA) {
                throw rechazo("Cada palabra clave tiene de " + Material.PALABRA_MINIMA + " a " + Material.PALABRA_MAXIMA
                        + " caracteres: revisa «" + p + "».");
            }
        }
        String enlace = null;
        if (!tipo.tieneArchivo()) {
            enlace = d.enlaceUrl() == null ? "" : d.enlaceUrl().strip();
            if (!enlace.matches("https://[^\\s]{4,}") || enlace.length() > Material.ENLACE_MAXIMO) {
                throw rechazo("El enlace tiene que empezar con https:// y tener hasta " + Material.ENLACE_MAXIMO + " caracteres.");
            }
        }
        return new Validado(nombre, descripcion, palabras, enlace);
    }

    /** Valida el tipo, el tamaño de la marca y la firma; luego lo guarda con una clave nueva. Si el almacén falla, sube el 502. */
    private Material.Archivo guardarArchivo(UUID marcaId, TipoDeMaterial tipo, Subida archivo) {
        if (archivo == null) throw invalido("Falta el archivo de " + tipo.queEs() + ".");
        Ajustes ajustes = repositorio.ajustes(marcaId).orElseGet(Ajustes::techos);
        long maximo = (long) ajustes.topeMb(tipo) * ArchivosPermitidos.MB;
        String mime = ArchivosPermitidos.exigir(archivo.contentType(), archivo.contenido(), tipo.mimes(), maximo, tipo.queEs());
        String limpio = archivo.nombre() == null || archivo.nombre().isBlank() ? tipo.name().toLowerCase(Locale.ROOT)
                : archivo.nombre().strip().replaceAll("[^A-Za-z0-9._-]", "_");
        String clave = "marcas/" + marcaId + "/material/" + UUID.randomUUID() + "-" + limpio.toLowerCase(Locale.ROOT);
        almacen.guardar(clave, archivo.contenido(), mime);
        return new Material.Archivo(clave, limpio, mime, archivo.contenido().length);
    }

    private ConsultaDeMarcas.Datos existente(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private void activa(UUID marcaId) {
        if (existente(marcaId).archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar su biblioteca.");
        }
    }

    private Material deLaMarca(UUID marcaId, UUID id) {
        return repositorio.material(id).filter(m -> m.marcaId().equals(marcaId))
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa pieza no existe en la marca."));
    }

    private static RechazoConCodigoException rechazo(String mensaje) {
        return new RechazoConCodigoException(422, "material_invalido", mensaje);
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(400, "archivo_invalido", mensaje);
    }
}
