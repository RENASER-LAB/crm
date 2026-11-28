package com.renaser.crm.renaser_crm.marcas.web;

import com.renaser.crm.renaser_crm.marcas.aplicacion.AtribucionPorMarca;
import com.renaser.crm.renaser_crm.marcas.aplicacion.AjustesDeTestimonios;
import com.renaser.crm.renaser_crm.marcas.aplicacion.GestionarMarcas;
import com.renaser.crm.renaser_crm.marcas.aplicacion.GestionarMarcas.MarcaConCuentas;
import com.renaser.crm.renaser_crm.marcas.aplicacion.LogoDeMarca;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.io.IOException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Marcas para la consola (spec 029). Bajo {@code /api/admin}, que ya va en el {@code basic_auth} de Caddy; se enciende con
 * {@code RENASER_GESTION_EVENTOS}. No hay {@code DELETE}: una marca nunca se elimina, se archiva y se restaura.
 */
@RestController
@RequestMapping("/api/admin/marcas")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class MarcasController {

    private static final String ACTOR = "CONSOLA";

    private final GestionarMarcas marcas;
    private final AtribucionPorMarca atribucion;
    private final LogoDeMarca logos;
    private final AjustesDeTestimonios testimonios;

    public MarcasController(GestionarMarcas marcas, AtribucionPorMarca atribucion, LogoDeMarca logos, AjustesDeTestimonios testimonios) {
        this.testimonios = testimonios;
        this.marcas = marcas;
        this.atribucion = atribucion;
        this.logos = logos;
    }

    /** Iniciales y color son opcionales: si faltan se proponen. */
    public record MarcaRequest(String nombre, String iniciales, String color, String voz, Boolean pedirTestimonios,
                               Integer minutosRecordatorio, Integer minutosAviso) {
    }

    @GetMapping
    public List<MarcaResponse> listar(@RequestParam(defaultValue = "true") boolean archivadas) {
        return marcas.listar(archivadas).stream().map(MarcaResponse::de).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MarcaResponse crear(@RequestBody MarcaRequest cuerpo) {
        var creada = marcas.crear(cuerpo.nombre(), cuerpo.iniciales(), cuerpo.color(), cuerpo.voz(), ACTOR);
        return conAjustes(creada, cuerpo);
    }

    @GetMapping("/{id}")
    public MarcaResponse detalle(@PathVariable UUID id) {
        return MarcaResponse.de(marcas.detalle(id), testimonios.de(id));
    }

    @PutMapping("/{id}")
    public MarcaResponse editar(@PathVariable UUID id, @RequestBody MarcaRequest cuerpo) {
        return conAjustes(marcas.editar(id, cuerpo.nombre(), cuerpo.iniciales(), cuerpo.color(), cuerpo.voz(), ACTOR), cuerpo);
    }

    /** Spec 044: los interruptores de testimonios y los minutos del publicador viajan opcionales con la marca; sin ellos, todo igual que antes. */
    private MarcaResponse conAjustes(MarcaConCuentas marca, MarcaRequest cuerpo) {
        UUID id = marca.marca().id();
        var ajustes = testimonios.fijar(id, cuerpo.pedirTestimonios(), cuerpo.minutosRecordatorio(), cuerpo.minutosAviso());
        return MarcaResponse.de(marca, ajustes);
    }

    /**
     * Registros de los eventos de la marca por la cuenta de Meta que trajo a la gente, incluidas las de otras marcas
     * (spec 029, reglas 16 y 17). {@code desde} y {@code hasta} son fechas {@code AAAA-MM-DD}, ambas incluidas y opcionales.
     */
    @GetMapping("/{id}/atribucion")
    public AtribucionPorMarca.Reporte atribucion(@PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return atribucion.de(id, desde, hasta);
    }

    /** Sube o reemplaza el logo (PNG o JPEG, hasta 5 MB). */
    @PostMapping("/{id}/logo")
    public MarcaResponse subirLogo(@PathVariable UUID id, @RequestParam("archivo") MultipartFile archivo) throws IOException {
        logos.subir(id, archivo.getOriginalFilename(), archivo.getContentType(), archivo.getBytes(), ACTOR);
        return MarcaResponse.de(marcas.detalle(id));
    }

    @GetMapping("/{id}/logo")
    public ResponseEntity<byte[]> logo(@PathVariable UUID id) {
        LogoDeMarca.Archivo a = logos.leer(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(a.mime()))
                .header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noCache()).body(a.contenido());
    }

    @DeleteMapping("/{id}/logo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quitarLogo(@PathVariable UUID id) {
        logos.quitar(id, ACTOR);
    }

    @PostMapping("/{id}/archivar")
    public MarcaResponse archivar(@PathVariable UUID id) {
        return MarcaResponse.de(marcas.archivar(id, ACTOR));
    }

    @PostMapping("/{id}/restaurar")
    public MarcaResponse restaurar(@PathVariable UUID id) {
        return MarcaResponse.de(marcas.restaurar(id, ACTOR));
    }

    /** {@code archivada} es la marca fuera de uso; {@code cuentas}, cuántas cuentas de Meta tiene asignadas. */
    public record MarcaResponse(UUID id, String nombre, String slug, String iniciales, String color, boolean archivada,
                                java.time.Instant archivadaEn, int cuentas, int eventos, String voz, boolean tieneLogo,
                                Boolean pedirTestimonios, Integer minutosRecordatorio, Integer minutosAviso) {

        static MarcaResponse de(MarcaConCuentas m) {
            return de(m, null);
        }

        /** Con los ajustes de la spec 044; en la lista van nulos y no cambian lo que la consola ya leía. */
        static MarcaResponse de(MarcaConCuentas m, AjustesDeTestimonios.Ajustes a) {
            var x = m.marca();
            return new MarcaResponse(x.id(), x.nombre(), x.slug(), x.iniciales(), x.color(), x.archivada(), x.archivadaEn(),
                    m.cuentas(), m.eventos(), x.voz(), x.tieneLogo(), a == null ? null : a.pedirTestimonios(),
                    a == null ? null : a.minutosRecordatorio(), a == null ? null : a.minutosAviso());
        }
    }
}
