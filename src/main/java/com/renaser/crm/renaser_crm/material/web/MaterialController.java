package com.renaser.crm.renaser_crm.material.web;

import com.renaser.crm.renaser_crm.material.aplicacion.GestionMaterial;
import com.renaser.crm.renaser_crm.material.aplicacion.GestionMaterial.Datos;
import com.renaser.crm.renaser_crm.material.aplicacion.GestionMaterial.Subida;
import com.renaser.crm.renaser_crm.material.dominio.Material;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * La biblioteca de material de una marca para la consola (spec 040, C6). Bajo {@code /api/admin}, detrás de la clave del panel; se enciende
 * con {@code RENASER_GESTION_EVENTOS}. Un {@code ENLACE} entra como JSON; los demás tipos, como multipart con el archivo.
 */
@RestController
@RequestMapping("/api/admin/marcas/{marcaId}/material")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class MaterialController {

    private static final String ACTOR = "CONSOLA";

    private final GestionMaterial material;

    public MaterialController(GestionMaterial material) {
        this.material = material;
    }

    /** El cuerpo JSON de un enlace. */
    public record EnlaceRequest(String tipo, String nombre, String descripcion, List<String> palabras, String enlaceUrl) {
    }

    public record MaterialResponse(UUID id, UUID marcaId, String tipo, String nombre, String descripcion, List<String> palabras,
                                   String mime, Long bytes, String archivoNombre, String enlaceUrl, boolean activo, Instant creadaEn,
                                   Instant actualizadaEn) {
        static MaterialResponse de(Material m) {
            var a = m.archivo();
            return new MaterialResponse(m.id(), m.marcaId(), m.tipo().name(), m.nombre(), m.descripcion(), m.palabras(),
                    a == null ? null : a.mime(), a == null ? null : a.bytes(), a == null ? null : a.nombre(), m.enlaceUrl(),
                    m.activo(), m.creadaEn(), m.actualizadaEn());
        }
    }

    public record PaginaResponse(List<MaterialResponse> items, int pagina, int tamano, long total) {
    }

    @GetMapping
    public PaginaResponse listar(@PathVariable UUID marcaId, @RequestParam(required = false) String tipo,
                                 @RequestParam(required = false) String estado, @RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "0") int pagina) {
        Boolean activo = estado == null || estado.isBlank() ? null : switch (estado.toUpperCase(java.util.Locale.ROOT)) {
            case "ACTIVA" -> Boolean.TRUE;
            case "INACTIVA" -> Boolean.FALSE;
            default -> throw new RechazoConCodigoException(422, "material_invalido", "El estado es ACTIVA o INACTIVA.");
        };
        var p = material.listar(marcaId, tipoDe(tipo, false), activo, q, pagina);
        return new PaginaResponse(p.items().stream().map(MaterialResponse::de).toList(), p.pagina(), p.tamano(), p.total());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MaterialResponse crear(@PathVariable UUID marcaId, @RequestParam String tipo, @RequestParam String nombre,
                                  @RequestParam(required = false) String descripcion,
                                  @RequestParam(required = false) List<String> palabras,
                                  @RequestParam(required = false) String enlaceUrl,
                                  @RequestParam(value = "archivo", required = false) MultipartFile archivo) throws IOException {
        return MaterialResponse.de(material.crear(marcaId, tipoDe(tipo, true), new Datos(nombre, descripcion, palabras, enlaceUrl),
                subida(archivo), ACTOR));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MaterialResponse crearEnlace(@PathVariable UUID marcaId, @RequestBody EnlaceRequest c) {
        TipoDeMaterial tipo = c.tipo() == null ? TipoDeMaterial.ENLACE : tipoDe(c.tipo(), true);
        return MaterialResponse.de(material.crear(marcaId, tipo, new Datos(c.nombre(), c.descripcion(), c.palabras(), c.enlaceUrl()),
                null, ACTOR));
    }

    @GetMapping("/{id}")
    public MaterialResponse detalle(@PathVariable UUID marcaId, @PathVariable UUID id) {
        return MaterialResponse.de(material.detalle(marcaId, id));
    }

    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MaterialResponse editar(@PathVariable UUID marcaId, @PathVariable UUID id, @RequestParam String nombre,
                                   @RequestParam(required = false) String descripcion,
                                   @RequestParam(required = false) List<String> palabras,
                                   @RequestParam(required = false) String enlaceUrl,
                                   @RequestParam(value = "archivo", required = false) MultipartFile archivo) throws IOException {
        return MaterialResponse.de(material.editar(marcaId, id, new Datos(nombre, descripcion, palabras, enlaceUrl), subida(archivo), ACTOR));
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MaterialResponse editarJson(@PathVariable UUID marcaId, @PathVariable UUID id, @RequestBody EnlaceRequest c) {
        return MaterialResponse.de(material.editar(marcaId, id, new Datos(c.nombre(), c.descripcion(), c.palabras(), c.enlaceUrl()), null, ACTOR));
    }

    @PostMapping("/{id}/desactivar")
    public MaterialResponse desactivar(@PathVariable UUID marcaId, @PathVariable UUID id) {
        return MaterialResponse.de(material.desactivar(marcaId, id, ACTOR));
    }

    @PostMapping("/{id}/activar")
    public MaterialResponse activar(@PathVariable UUID marcaId, @PathVariable UUID id) {
        return MaterialResponse.de(material.activar(marcaId, id, ACTOR));
    }

    /** La vista previa: el archivo con el tipo con que se guardó, sin caché. */
    @GetMapping("/{id}/archivo")
    public ResponseEntity<byte[]> archivo(@PathVariable UUID marcaId, @PathVariable UUID id) {
        GestionMaterial.Archivo a = material.leerArchivo(marcaId, id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(a.mime())).header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore()).body(a.contenido());
    }

    private static Subida subida(MultipartFile archivo) throws IOException {
        return archivo == null || archivo.isEmpty() ? null
                : new Subida(archivo.getOriginalFilename(), archivo.getContentType(), archivo.getBytes());
    }

    private static TipoDeMaterial tipoDe(String tipo, boolean obligatorio) {
        if (tipo == null || tipo.isBlank()) {
            if (obligatorio) throw new RechazoConCodigoException(422, "material_invalido", "Falta el tipo de la pieza.");
            return null;
        }
        try {
            return TipoDeMaterial.valueOf(tipo.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new RechazoConCodigoException(422, "material_invalido", "El tipo es IMAGEN, VIDEO, AUDIO, PDF o ENLACE.");
        }
    }
}
