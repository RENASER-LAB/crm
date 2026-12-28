package com.renaser.crm.renaser_crm.archivosdechat.web;

import com.renaser.crm.renaser_crm.archivosdechat.ArchivosDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.ArchivosDeChat.Pedido;
import com.renaser.crm.renaser_crm.archivosdechat.Stickers;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.TipoDeArchivo;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Subir, cancelar y ver los archivos del chat (spec 053). Va bajo {@code /api/bandeja}, así que lo protege la misma clave que al resto de la
 * bandeja. Mandarlos es el envío de siempre ({@code POST …/mensajes}) con el id del archivo.
 */
@RestController
@RequestMapping("/api/bandeja/conversaciones/{id}")
class ArchivosDeChatController {

    private final ArchivosDeChat archivos;
    private final Stickers stickers;

    ArchivosDeChatController(ArchivosDeChat archivos, Stickers stickers) {
        this.archivos = archivos;
        this.stickers = stickers;
    }

    record Solicitud(UUID archivo_id, String clase, String nombre, String tipo, long bytes, Boolean nota_de_voz, Integer ancho, Integer alto,
                     Integer segundos, UUID sticker_id) { }

    record Estado(UUID archivo_id, String estado) {
        static ResponseEntity<Estado> de(ArchivoDeChat a) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Estado(a.id(), a.estado()));
        }
    }

    /**
     * Antes de subir: comprueba el tipo, el peso y que a ese chat se le pueda escribir ahora. Repetirlo dice cómo va. Con {@code sticker_id} no hay nada
     * que subir: queda listo con una copia del sticker del equipo.
     */
    @PostMapping("/archivos")
    ResponseEntity<Estado> registrar(@PathVariable UUID id, @RequestBody Solicitud s) {
        if (s.sticker_id() != null) return Estado.de(stickers.ponerEnElChat(id, s.archivo_id(), s.sticker_id()));
        return Estado.de(archivos.registrar(id, new Pedido(s.archivo_id(), s.clase(), s.nombre(), s.tipo(), s.bytes(),
                Boolean.TRUE.equals(s.nota_de_voz()), s.ancho(), s.alto(), s.segundos())));
    }

    /** Los bytes, tal cual en el cuerpo: así nunca se cargan enteros en memoria. */
    @PutMapping("/archivos/{archivoId}")
    ResponseEntity<Estado> subir(@PathVariable UUID id, @PathVariable UUID archivoId, HttpServletRequest peticion) throws IOException {
        InputStream cuerpo = peticion.getInputStream();
        boolean sigueLlegando = true;
        try {
            return Estado.de(archivos.subir(id, archivoId, cuerpo));
        } catch (RechazoConCodigoException e) {
            sigueLlegando = !"subida_incompleta".equals(e.getCodigo());
            throw e;
        } finally {
            // Si se contesta sin leer el resto, el servidor corta la conexión y el navegador no llega a ver la respuesta.
            if (sigueLlegando) descartar(cuerpo);
        }
    }

    @DeleteMapping("/archivos/{archivoId}")
    ResponseEntity<Void> cancelar(@PathVariable UUID id, @PathVariable UUID archivoId) {
        archivos.cancelar(id, archivoId);
        return ResponseEntity.noContent().build();
    }

    /** El archivo para verlo en el chat. Es la misma ruta que los recibidos: el proxy ya deja que una foto o un video la pidan con su cookie. */
    @GetMapping(value = "/mensajes/{archivoId}/medio", params = "archivo=true")
    ResponseEntity<Resource> ver(@PathVariable UUID id, @PathVariable UUID archivoId,
                                 @RequestHeader(value = HttpHeaders.RANGE, required = false) String rango) {
        ArchivoDeChat a = archivos.deEsteChat(id, archivoId).filter(ArchivoDeChat::listo).orElseThrow(() ->
                new RechazoConCodigoException(404, "medio_no_disponible", "Ese archivo ya no está disponible."));
        return ArchivoServido.de(archivos, a, rango);
    }

    static void descartar(InputStream cuerpo) {
        try {
            byte[] b = new byte[64 * 1024];
            long total = 0;
            int n;
            while (total <= TipoDeArchivo.TOPE && (n = cuerpo.read(b)) >= 0) total += n;
        } catch (IOException ignorado) {
            // Ya se fue.
        }
    }
}
