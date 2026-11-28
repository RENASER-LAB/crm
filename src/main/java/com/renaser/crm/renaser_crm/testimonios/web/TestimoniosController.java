package com.renaser.crm.renaser_crm.testimonios.web;

import com.renaser.crm.renaser_crm.testimonios.aplicacion.ConsultarBanco;
import com.renaser.crm.renaser_crm.testimonios.aplicacion.GestionTestimonios;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * El banco de testimonios en la consola (spec 044, G8; tag {@code grupos-clases}). Sin teléfonos; por defecto solo con permiso. Sin lógica aquí: cada ruta
 * llama a {@link ConsultarBanco} o a {@link GestionTestimonios}. Detrás de la clave del panel y apagado sin {@code RENASER_GESTION_EVENTOS}.
 */
@RestController
@RequestMapping("/api/admin/testimonios")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class TestimoniosController {

    public record Transcripcion(String texto, Long expectedRevision) {
    }

    /** {@code url} firmada de 15 minutos. */
    public record EnlaceDelArchivo(String url, String venceEn) {
    }

    private final ConsultarBanco banco;
    private final GestionTestimonios gestion;

    public TestimoniosController(ConsultarBanco banco, GestionTestimonios gestion) {
        this.banco = banco;
        this.gestion = gestion;
    }

    @GetMapping
    public ConsultarBanco.Banco listar(@RequestParam(required = false) UUID marcaId, @RequestParam(required = false) String permiso,
                                       @RequestParam(required = false) String programa, @RequestParam(required = false) UUID campanaId,
                                       @RequestParam(required = false) String estado) {
        return banco.listar(marcaId, permiso, programa, campanaId, estado);
    }

    @GetMapping("/{id}")
    public ConsultarBanco.Vista uno(@PathVariable UUID id) {
        return banco.uno(id);
    }

    @GetMapping("/{id}/archivo")
    public EnlaceDelArchivo archivo(@PathVariable UUID id) {
        var e = banco.enlaceDelArchivo(id);
        return new EnlaceDelArchivo(e.url(), e.venceEn().toString());
    }

    @PutMapping("/{id}/transcripcion")
    public ConsultarBanco.Vista transcribir(@PathVariable UUID id, @RequestBody Transcripcion cuerpo) {
        return banco.vistaDe(gestion.transcribir(id, cuerpo.texto(), cuerpo.expectedRevision()));
    }

    @PostMapping("/{id}/revocar")
    public ConsultarBanco.Vista revocar(@PathVariable UUID id) {
        return banco.vistaDe(gestion.revocar(id));
    }
}
