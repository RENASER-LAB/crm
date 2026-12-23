package com.renaser.crm.renaser_crm.archivosdechat.web;

import com.renaser.crm.renaser_crm.archivosdechat.ArchivosDeChat;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /archivos/chat/{id}}: lo que baja WhatsApp para mandar un archivo del chat (spec 053). Público a propósito (Meta no tiene la clave del
 * panel), pero solo con un enlace firmado y en plazo: sin firma válida, {@code 404}, como si no existiera.
 */
@RestController
class ArchivoPublicoController {

    private final ArchivosDeChat archivos;

    ArchivoPublicoController(ArchivosDeChat archivos) {
        this.archivos = archivos;
    }

    @GetMapping("/archivos/chat/{id}")
    ResponseEntity<Resource> archivo(@PathVariable String id, @RequestParam(defaultValue = "0") long exp, @RequestParam(required = false) String firma,
                                     @RequestHeader(value = HttpHeaders.RANGE, required = false) String rango) {
        UUID archivo;
        try {
            archivo = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
        return archivos.porEnlace(archivo, exp, firma).map(a -> ArchivoServido.de(archivos, a, rango)).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
