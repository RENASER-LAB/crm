package com.renaser.crm.renaser_crm.archivosdechat.web;

import com.renaser.crm.renaser_crm.archivosdechat.ArchivosDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Cómo sale un archivo del chat, para la consola y para WhatsApp: con su tipo comprobado al subirlo, sin que el navegador lo adivine ni ejecute nada, y
 * por partes si las piden (un video se adelanta sin bajarlo entero). Un documento siempre se descarga.
 */
final class ArchivoServido {

    private static final String CSP = "sandbox; default-src 'none'";

    private ArchivoServido() { }

    static ResponseEntity<Resource> de(ArchivosDeChat archivos, ArchivoDeChat a, String rango) {
        long desde = 0;
        long hasta = a.bytes() - 1;
        HttpStatus estado = HttpStatus.OK;
        List<HttpRange> pedidos;
        try {
            pedidos = HttpRange.parseRanges(rango);
        } catch (IllegalArgumentException e) {
            pedidos = List.of();
        }
        if (pedidos.size() == 1) {
            desde = pedidos.getFirst().getRangeStart(a.bytes());
            hasta = pedidos.getFirst().getRangeEnd(a.bytes());
            if (desde > hasta || desde >= a.bytes()) {
                return base(ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)).header(HttpHeaders.CONTENT_RANGE, "bytes */" + a.bytes())
                        .build();
            }
            estado = HttpStatus.PARTIAL_CONTENT;
        }
        long largo = hasta - desde + 1;
        var respuesta = base(ResponseEntity.status(estado)).header(HttpHeaders.CONTENT_TYPE, a.tipoParaServir())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes").contentLength(largo)
                .header(HttpHeaders.CONTENT_DISPOSITION, ("document".equals(a.clase()) ? ContentDisposition.attachment() : ContentDisposition.inline())
                        .filename(a.nombre(), StandardCharsets.UTF_8).build().toString());
        if (estado == HttpStatus.PARTIAL_CONTENT) respuesta.header(HttpHeaders.CONTENT_RANGE, "bytes " + desde + "-" + hasta + "/" + a.bytes());
        return respuesta.body(new InputStreamResource(archivos.abrir(a, desde, largo)));
    }

    private static ResponseEntity.BodyBuilder base(ResponseEntity.BodyBuilder r) {
        return r.cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").header("Content-Security-Policy", CSP);
    }
}
