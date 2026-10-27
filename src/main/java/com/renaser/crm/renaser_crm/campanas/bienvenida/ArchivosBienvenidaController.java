package com.renaser.crm.renaser_crm.campanas.bienvenida;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /archivos/bienvenida}: lo que descarga WhatsApp (Meta) para mandar la imagen, el video o el documento de
 * una bienvenida (specs/019). Público a propósito (Meta no tiene la clave del panel), pero solo con un enlace firmado
 * por {@link EnlacesFirmados} y en plazo: sin firma válida, {@code 404}, como si no existiera.
 */
@RestController
public class ArchivosBienvenidaController {

    private final EnlacesFirmados enlaces;
    private final GestionBienvenidas gestion;

    public ArchivosBienvenidaController(EnlacesFirmados enlaces, GestionBienvenidas gestion) {
        this.enlaces = enlaces;
        this.gestion = gestion;
    }

    @GetMapping(EnlacesFirmados.RUTA)
    public ResponseEntity<byte[]> archivo(@RequestParam(required = false) String clave,
                                          @RequestParam(required = false) String mime,
                                          @RequestParam(defaultValue = "0") long exp,
                                          @RequestParam(required = false) String firma) {
        if (!enlaces.valido(clave, mime, exp, firma)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime))
                .cacheControl(CacheControl.noStore()).body(gestion.leer(clave));
    }
}
