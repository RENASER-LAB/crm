package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.marcas.dominio.Marca;
import com.renaser.crm.renaser_crm.shared.ArchivosPermitidos;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El logo de la marca (spec 038, C1): subirlo, leerlo y quitarlo. PNG o JPEG de hasta 5 MB, guardado en el almacén de
 * archivos con una clave nueva en cada subida; quitarlo solo suelta la referencia (el archivo queda, como en las
 * bienvenidas). Una marca archivada no admite logo nuevo ni se le quita el que tiene.
 */
@Service
public class LogoDeMarca {

    public static final long MAXIMO_BYTES = 5 * ArchivosPermitidos.MB;

    /** Lo que se devuelve al leer: el archivo y el tipo con que se sirve. */
    public record Archivo(byte[] contenido, String mime, String nombre) {
    }

    private final RepositorioDeMarcas repositorio;
    private final AlmacenDeArchivos almacen;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public LogoDeMarca(RepositorioDeMarcas repositorio, AlmacenDeArchivos almacen, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.almacen = almacen;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** Guarda el archivo primero: si el almacén falla, la base no se toca. */
    @Transactional
    public Marca subir(UUID id, String nombre, String contentType, byte[] contenido, String actor) {
        Marca marca = activa(id);
        String mime = ArchivosPermitidos.exigir(contentType, contenido, ArchivosPermitidos.IMAGENES, MAXIMO_BYTES,
                "el logo de la marca");
        String limpio = nombre == null || nombre.isBlank() ? "logo" : nombre.strip().replaceAll("[^A-Za-z0-9._-]", "_");
        String clave = "marcas/" + id + "/logo/" + UUID.randomUUID() + "-" + limpio.toLowerCase(Locale.ROOT);
        almacen.guardar(clave, contenido, mime);
        var ahora = reloj.instant();
        repositorio.guardarLogo(id, new Marca.Logo(clave, limpio, mime, contenido.length), ahora);
        auditoria.registrar(actor, Acciones.MARCA_LOGO_ACTUALIZADO, "marca", id, null, "nombre=" + marca.nombre() + "; logo=subido");
        return repositorio.marca(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Archivo leer(UUID id) {
        Marca marca = existente(id);
        if (!marca.tieneLogo()) throw new RecursoNoEncontradoException("La marca no tiene logo.");
        return new Archivo(almacen.leer(marca.logo().clave()), marca.logo().mime(), marca.logo().nombre());
    }

    @Transactional
    public void quitar(UUID id, String actor) {
        Marca marca = activa(id);
        if (!marca.tieneLogo()) return;
        repositorio.guardarLogo(id, null, reloj.instant());
        auditoria.registrar(actor, Acciones.MARCA_LOGO_ACTUALIZADO, "marca", id, null, "nombre=" + marca.nombre() + "; logo=quitado");
    }

    private Marca existente(UUID id) {
        return repositorio.marca(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private Marca activa(UUID id) {
        Marca marca = existente(id);
        if (marca.archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar su logo.");
        }
        return marca;
    }
}
