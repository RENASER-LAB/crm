package com.renaser.crm.renaser_crm.archivosdechat.web;

import com.renaser.crm.renaser_crm.archivosdechat.Stickers;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.Sticker;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.TipoDeArchivo;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Los stickers del equipo (spec 055), con la misma clave que el resto de la bandeja. Mandar uno es {@link ArchivosDeChatController}. */
@RestController
@RequestMapping("/api/bandeja")
class StickersController {

    private final Stickers stickers;

    StickersController(Stickers stickers) {
        this.stickers = stickers;
    }

    /** {@code huella}: con ella el chat sabe si un sticker que recibió ya está guardado. */
    record Uno(UUID id, String huella, boolean animado, long bytes) {
        static Uno de(Sticker s) {
            return new Uno(s.id(), s.huella(), s.animado(), s.bytes());
        }
    }

    record Todos(List<Uno> items, int tope) { }

    @GetMapping("/stickers")
    ResponseEntity<Todos> todos() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Todos(stickers.todos().stream().map(Uno::de).toList(), Stickers.TOPE));
    }

    /** La imagen. Un sticker nunca cambia: el navegador la pide una sola vez. El proxy deja que la pida con su cookie, como las fotos del chat. */
    @GetMapping("/stickers/{id}/medio")
    ResponseEntity<byte[]> ver(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable())
                .contentType(MediaType.parseMediaType(TipoDeArchivo.WEBP.mime())).header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", ArchivoServido.CSP).body(stickers.bytes(id));
    }

    /** Uno creado en el navegador: los bytes tal cual en el cuerpo. */
    @PostMapping("/stickers")
    ResponseEntity<Uno> crear(HttpServletRequest peticion) {
        try {
            InputStream cuerpo = peticion.getInputStream();
            try {
                return una(stickers.guardar(cuerpo));
            } finally {
                ArchivosDeChatController.descartar(cuerpo);
            }
        } catch (IOException e) {
            throw new RechazoConCodigoException(400, "subida_incompleta", "El sticker no llegó completo. Vuelve a intentarlo.");
        }
    }

    /** Guardar el sticker de un mensaje: lo busca el servidor. {@code archivo=true}: lo mandó el equipo, como en {@code …/medio}. */
    @PostMapping("/conversaciones/{id}/mensajes/{mensajeId}/sticker")
    ResponseEntity<Uno> guardar(@PathVariable UUID id, @PathVariable UUID mensajeId, @RequestParam(defaultValue = "false") boolean archivo) {
        try {
            return una(archivo ? stickers.guardarEnviado(id, mensajeId) : stickers.guardarRecibido(id, mensajeId));
        } catch (IOException e) {
            throw new RechazoConCodigoException(503, "bandeja_no_disponible", "Sin conexión con el bot. Vuelve a intentarlo en un momento.");
        }
    }

    @DeleteMapping("/stickers/{id}")
    ResponseEntity<Void> quitar(@PathVariable UUID id) {
        stickers.quitar(id);
        return ResponseEntity.noContent().build();
    }

    /** Deshacer. */
    @PostMapping("/stickers/{id}/recuperar")
    ResponseEntity<Void> recuperar(@PathVariable UUID id) {
        stickers.recuperar(id);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<Uno> una(Sticker s) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Uno.de(s));
    }
}
