package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.Aprobacion;
import com.renaser.crm.renaser_crm.campanas.aplicacion.ArreglosDeHtml;
import com.renaser.crm.renaser_crm.campanas.aplicacion.ConsultasCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.FraseDeEntrada;
import com.renaser.crm.renaser_crm.campanas.aplicacion.DescarteDeHallazgos;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionVariantes;
import com.renaser.crm.renaser_crm.campanas.aplicacion.PasosDeLanding;
import com.renaser.crm.renaser_crm.campanas.aplicacion.DatoInvalidoException;
import com.renaser.crm.renaser_crm.campanas.aplicacion.MapeoJson;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionDelGenerador;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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
 * Variantes, versiones, revisión, mapeo, aprobación y HTML final ({@code contracts/campanas-api.yaml}).
 *
 * <p><b>El HTML nunca se renderiza en el origen de la consola.</b> La vista previa sale en
 * {@code text/plain} y como adjunto: la consola la mete en un {@code <iframe srcdoc sandbox>} sin
 * {@code allow-same-origin}, y si alguien abre la URL a mano el navegador la descarga en vez de
 * ejecutar los scripts de diseño con la sesión del panel. El HTML final va como adjunto por lo mismo.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class VariantesAdminController {

    public record VarianteEditar(String nombre, String saludoWa) {
    }

    public record Duplicar(UUID campanaId, String nombre) {
    }

    /** {@code dominio}: uno de {@code dominiosLandings}; vacío conserva el que tenía (o el principal). */
    public record RutaUrl(String rutaUrl, String dominio) {
    }

    public record Descartar(String motivo) {
    }

    public record Mapeo(List<Aprobacion.OpcionPedida> opciones) {
    }

    public record Aprobar(Boolean confirmoRevisionManual) {
    }

    private final GestionVariantes variantes;
    private final ConsultasCampanas consultas;
    private final DescarteDeHallazgos descartes;
    private final Aprobacion aprobacion;
    private final ArreglosDeHtml arreglos;
    private final PasosDeLanding pasos;
    private final FraseDeEntrada frases;

    public VariantesAdminController(GestionVariantes variantes, ConsultasCampanas consultas,
                                    DescarteDeHallazgos descartes, Aprobacion aprobacion,
                                    ArreglosDeHtml arreglos, PasosDeLanding pasos, FraseDeEntrada frases) {
        this.frases = frases;
        this.pasos = pasos;
        this.variantes = variantes;
        this.consultas = consultas;
        this.descartes = descartes;
        this.aprobacion = aprobacion;
        this.arreglos = arreglos;
    }

    @GetMapping("/variantes/{varianteId}")
    public ConsultasCampanas.VarianteDetalle detalle(@PathVariable UUID varianteId) {
        return consultas.variante(varianteId);
    }

    @PutMapping("/variantes/{varianteId}")
    public ConsultasCampanas.VarianteDetalle editar(@PathVariable UUID varianteId,
                                                    @RequestBody VarianteEditar peticion) {
        variantes.editar(varianteId, peticion.nombre(), peticion.saludoWa());
        ConsultasCampanas.VarianteDetalle detalle = consultas.variante(varianteId);
        return detalle.conAvisos(frases.avisos(detalle.campanaId(), varianteId, peticion.saludoWa()));
    }

    /** «Ruta URL» de la landing: {@code https://<su dominio de landings>/<ruta>}. Vacía o {@code null} la quita. */
    @PutMapping("/variantes/{varianteId}/ruta-url")
    public ConsultasCampanas.VarianteDetalle rutaUrl(@PathVariable UUID varianteId, @RequestBody RutaUrl peticion) {
        variantes.fijarRutaUrl(varianteId, peticion == null ? null : peticion.rutaUrl(),
                peticion == null ? null : peticion.dominio());
        pasos.linkCambiado(varianteId);
        return consultas.variante(varianteId);
    }

    @PostMapping("/variantes/{varianteId}/archivar")
    public ConsultasCampanas.VarianteDetalle archivar(@PathVariable UUID varianteId) {
        variantes.archivar(varianteId);
        return consultas.variante(varianteId);
    }

    @PostMapping("/variantes/{varianteId}/duplicar")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsultasCampanas.VarianteDetalle duplicar(@PathVariable UUID varianteId, @RequestBody Duplicar peticion) {
        if (peticion.campanaId() == null) {
            throw new IllegalArgumentException("Falta la campaña de destino (campanaId)");
        }
        return consultas.variante(variantes.duplicar(varianteId, peticion.campanaId(), peticion.nombre()).getId());
    }

    /** 201 con la versión nueva; 200 y {@code sinCambios=true} si era idéntica a la vigente. */
    @PostMapping(path = "/variantes/{varianteId}/versiones", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ConsultasCampanas.VarianteDetalle> subir(@PathVariable UUID varianteId,
                                                                  @RequestParam("archivo") MultipartFile archivo) {
        GestionVariantes.Subida subida = variantes.subirVersion(varianteId, archivo.getOriginalFilename(),
                bytes(archivo));
        ConsultasCampanas.VarianteDetalle detalle = consultas.variante(varianteId).conSinCambios(subida.sinCambios());
        return ResponseEntity.status(subida.sinCambios() ? HttpStatus.OK : HttpStatus.CREATED).body(detalle);
    }

    /**
     * Sube un sitio del generador de landings (specs/010): el zip de la exportación, compilado con la base
     * {@code /l/<código>/v<numero>/}. 201 con la versión nueva; 409 si a la variante le toca otro número.
     *
     * <p>Desde la spec 025, {@code medicion} (opcional, JSON): el Pixel que usa, si se compiló con el real o el de
     * prueba, el prefijo y las etapas, para comparar la landing con Meta. Sin ella (un generador anterior) la consola
     * pide volver a publicarla. 422 si no cuadra (p. ej. un nombre en Meta que no es el del contrato).
     */
    @PostMapping(path = "/variantes/{varianteId}/sitios", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ConsultasCampanas.VarianteDetalle> subirSitio(@PathVariable UUID varianteId,
                                                                       @RequestParam("numero") int numero,
                                                                       @RequestParam("archivo") MultipartFile archivo,
                                                                       @RequestParam(value = "medicion", required = false)
                                                                       String medicion) {
        variantes.subirSitio(varianteId, numero, bytes(archivo), medicionDelGenerador(medicion));
        return ResponseEntity.status(HttpStatus.CREATED).body(consultas.variante(varianteId));
    }

    private static MedicionDelGenerador medicionDelGenerador(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MedicionDelGenerador.leer(json);
        } catch (RuntimeException e) {
            throw new DatoInvalidoException("La medición que mandó el generador no se puede leer");
        }
    }

    @GetMapping("/variantes/{varianteId}/versiones/{numero}/vista-previa")
    public ResponseEntity<String> vistaPrevia(@PathVariable UUID varianteId, @PathVariable int numero) {
        String html = variantes.vistaPrevia(varianteId, numero);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("vista-previa-v" + numero + ".html.txt").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(html);
    }

    @PostMapping("/variantes/{varianteId}/revisiones")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ConsultasCampanas.VarianteDetalle relanzar(@PathVariable UUID varianteId) {
        variantes.relanzarRevision(varianteId);
        return consultas.variante(varianteId);
    }

    @PostMapping("/hallazgos/{hallazgoId}/descartar")
    public ConsultasCampanas.HallazgoVista descartar(@PathVariable UUID hallazgoId,
                                                     @RequestBody(required = false) Descartar peticion) {
        var h = descartes.descartar(hallazgoId, peticion == null ? null : peticion.motivo());
        return new ConsultasCampanas.HallazgoVista(h.getId(), h.getTipo().name(), h.getSeveridad().name(),
                h.getOrigen().name(), h.getFragmento(), h.getEsperado(), h.getSugerencia(), h.getEstado().name(),
                h.getMotivoDescarte(), false, List.of());
    }

    /**
     * «Arreglar»: cambia en el HTML el texto de cada hallazgo por el elegido y sube el resultado como
     * versión nueva, que se revisa sola. Devuelve qué se aplicó y la variante ya con la versión nueva.
     */
    @PostMapping("/variantes/{varianteId}/arreglos")
    public Arreglado arreglar(@PathVariable UUID varianteId, @RequestBody Arreglos peticion) {
        var resultado = arreglos.arreglar(varianteId, peticion == null ? null : peticion.cambios());
        return new Arreglado(resultado, consultas.variante(varianteId));
    }

    public record Arreglos(List<ArreglosDeHtml.Cambio> cambios) {
    }

    public record Arreglado(ArreglosDeHtml.Resultado resultado, ConsultasCampanas.VarianteDetalle variante) {
    }

    @PutMapping("/variantes/{varianteId}/mapeo")
    public List<MapeoJson.Opcion> mapeo(@PathVariable UUID varianteId, @RequestBody Mapeo peticion) {
        return aprobacion.confirmarMapeo(varianteId, peticion.opciones());
    }

    @PostMapping("/variantes/{varianteId}/aprobar")
    public Aprobacion.Resultado aprobar(@PathVariable UUID varianteId,
                                        @RequestBody(required = false) Aprobar peticion) {
        return aprobacion.aprobar(varianteId, peticion != null && Boolean.TRUE.equals(peticion.confirmoRevisionManual()));
    }

    /**
     * {@code ?formato=fragmento}: la página lista para el bloque de código de Systeme.io, sin {@code <html>},
     * {@code <head>} ni {@code <body>}. Sin él (o {@code documento}), el documento completo de siempre.
     */
    @GetMapping("/variantes/{varianteId}/html-final")
    public ResponseEntity<byte[]> htmlFinal(@PathVariable UUID varianteId,
                                            @RequestParam(name = "formato", required = false) String formato) {
        boolean paraPegar;
        if (formato == null || formato.isBlank() || formato.equalsIgnoreCase("documento")) {
            paraPegar = false;
        } else if (formato.equalsIgnoreCase("fragmento")) {
            paraPegar = true;
        } else {
            throw new DatoInvalidoException("formato tiene que ser «fragmento» o «documento», no «" + formato + "»");
        }
        Aprobacion.HtmlFinal html = aprobacion.htmlFinal(varianteId, paraPegar);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(html.nombreArchivo()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(html.contenido());
    }

    private static byte[] bytes(MultipartFile archivo) {
        try {
            return archivo.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el archivo subido", e);
        }
    }
}
