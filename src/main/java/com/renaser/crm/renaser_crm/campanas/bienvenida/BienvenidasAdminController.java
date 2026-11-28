package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * «Al confirmarse» en la consola (specs/019): la bienvenida de una campaña o la de respaldo de un evento.
 * {@code dueno} es {@code campana} o {@code evento}.
 */
@RestController
@RequestMapping("/api/admin/bienvenidas")
public class BienvenidasAdminController {

    private final GestionBienvenidas gestion;

    public BienvenidasAdminController(GestionBienvenidas gestion) {
        this.gestion = gestion;
    }

    @GetMapping("/{dueno}/{duenoId}")
    public ResponseEntity<Vista> obtener(@PathVariable String dueno, @PathVariable UUID duenoId) {
        return gestion.de(dueno(dueno), duenoId).map(BienvenidasAdminController::vista)
                .map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{dueno}/{duenoId}")
    public Vista guardar(@PathVariable String dueno, @PathVariable UUID duenoId, @RequestBody Guardar g) {
        List<PasoBienvenida> pasos = g.pasos() == null ? List.of() : g.pasos().stream()
                .map(p -> new PasoBienvenida(p.posicion(), PasoBienvenida.Tipo.valueOf(p.tipo()), primera(p),
                        p.archivo() == null ? null : new PasoBienvenida.Archivo(p.archivo().clave(), p.archivo().nombre(),
                                p.archivo().mime(), p.archivo().bytes()),
                        p.plantillaRespaldo(), extras(p.redacciones())))
                .toList();
        return vista(gestion.guardar(dueno(dueno), duenoId,
                g.orden() == null ? null : Bienvenida.Orden.valueOf(g.orden()), pasos));
    }

    @DeleteMapping("/{dueno}/{duenoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrar(@PathVariable String dueno, @PathVariable UUID duenoId) {
        gestion.borrar(dueno(dueno), duenoId);
    }

    /** Sube la imagen, el video o el documento de un paso; devuelve lo que va en {@code pasos[].archivo}. */
    @PostMapping("/archivos")
    @ResponseStatus(HttpStatus.CREATED)
    public ArchivoVista subir(@RequestParam String tipo, @RequestParam("archivo") MultipartFile archivo) {
        try {
            PasoBienvenida.Archivo a = gestion.subir(PasoBienvenida.Tipo.valueOf(tipo), archivo.getOriginalFilename(),
                    archivo.getContentType(), archivo.getBytes());
            return new ArchivoVista(a.clave(), a.nombre(), a.mime(), a.bytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Bienvenida.Dueno dueno(String texto) {
        return switch (texto) {
            case "campana" -> Bienvenida.Dueno.CAMPANA;
            case "evento" -> Bienvenida.Dueno.EVENTO;
            default -> throw new IllegalArgumentException("El dueño de una bienvenida es «campana» o «evento»");
        };
    }

    private static Vista vista(Bienvenida b) {
        return new Vista(b.orden().name(), b.pasos().stream().map(p -> new PasoVista(p.posicion(), p.tipo().name(), p.texto(),
                p.archivo() == null ? null : new ArchivoVista(p.archivo().clave(), p.archivo().nombre(), p.archivo().mime(),
                        p.archivo().bytes()),
                p.plantillaRespaldo(), p.redacciones())).toList());
    }

    /** La primera redacción: la de {@code redacciones} si la consola la manda, y si no, {@code texto} como siempre. */
    private static String primera(PasoVista p) {
        return p.redacciones() == null || p.redacciones().isEmpty() ? p.texto() : p.redacciones().get(0);
    }

    private static List<String> extras(List<String> redacciones) {
        return redacciones == null || redacciones.size() < 2 ? List.of() : redacciones.subList(1, redacciones.size());
    }

    public record ArchivoVista(String clave, String nombre, String mime, long bytes) {
    }

    /** {@code redacciones} (spec 044, G9): de 1 a 3, la primera es el {@code texto}; ausente = una sola, como siempre. */
    public record PasoVista(int posicion, String tipo, String texto, ArchivoVista archivo, String plantillaRespaldo,
                            List<String> redacciones) {
    }

    /** @param orden {@code ANTES_DE_LA_ENTRADA} (por defecto) o {@code DESPUES_DE_LA_ENTRADA} */
    public record Guardar(String orden, List<PasoVista> pasos) {
    }

    public record Vista(String orden, List<PasoVista> pasos) {
    }
}
