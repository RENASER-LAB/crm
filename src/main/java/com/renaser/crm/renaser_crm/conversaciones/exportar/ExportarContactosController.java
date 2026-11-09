package com.renaser.crm.renaser_crm.conversaciones.exportar;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.NumerosConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * Descarga en Excel de quienes le escribieron al bot por WhatsApp, de todos los chats o de un evento (spec 024,
 * {@code contracts/crm-exportar-contactos.yaml}).
 *
 * <p>Vive bajo {@code /api/bandeja} pero no en {@code BandejaController}: este es el único endpoint de la bandeja que
 * no es un proxy y que escribe en {@code auditoria}; por eso va con su módulo y no en {@code api}
 * (Modulith no deja a {@code api} usar las tripas de {@code conversaciones}). Spring elige la ruta literal antes que el
 * {@code /api/bandeja/**} de «lista cerrada», así que no hay choque, y los errores del bot salen con los mismos códigos
 * ({@code 502 bandeja_credencial}, {@code 503 bandeja_no_disponible}).
 */
@RestController
public class ExportarContactosController {

    private static final Logger log = LoggerFactory.getLogger(ExportarContactosController.class);
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExportadorContactos exportador;
    private final NumerosConversacion numeros;
    private final ContactosDelEvento eventos;
    private final ObjectMapper json;
    private final Clock reloj;

    public ExportarContactosController(ExportadorContactos exportador, NumerosConversacion numeros,
                                       ContactosDelEvento eventos, ObjectMapper json, Clock reloj) {
        this.exportador = exportador;
        this.numeros = numeros;
        this.eventos = eventos;
        this.json = json;
        this.reloj = reloj;
    }

    /**
     * {@code cuentaId} (spec 025): solo quienes le escribieron a ese número de WhatsApp; se combina con {@code eventoId}.
     * Sin él, a todos los números, como antes.
     */
    @GetMapping("/api/bandeja/contactos/excel")
    public ResponseEntity<?> excel(@RequestParam(required = false) UUID eventoId,
                                   @RequestParam(required = false) UUID cuentaId) throws IOException {
        String slug = "todos";
        String delNumero = "";
        if (cuentaId != null) {
            var conocidos = numeros.porCuentaSiHay();
            // Si el bot no contesta la lista, él decide al pedir los contactos; si contesta y no está, no existe.
            if (!conocidos.isEmpty() && !conocidos.containsKey(cuentaId)) {
                return rechazo(404, "numero_no_encontrado", "Ese número de WhatsApp no existe.");
            }
            var numero = conocidos.get(cuentaId);
            if (numero != null && numero.nombre() != null) delNumero = "-" + slug(numero.nombre());
        }
        if (eventoId != null) {
            Optional<String> nombre = eventos.nombreDelEvento(eventoId);
            if (nombre.isEmpty()) return rechazo(404, "evento_no_encontrado", "Ese evento no existe.");
            slug = slug(nombre.get());
        }
        List<ExcelContactos.Fila> filas = exportador.filas(eventoId, cuentaId);
        if (filas.isEmpty()) return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        var salida = new ByteArrayOutputStream(Math.max(4096, filas.size() * 40));
        ExcelContactos.escribir(filas, salida);
        exportador.auditar(eventoId, cuentaId, filas.size());
        String archivo = "contactos-bot-" + slug + delNumero + "-" + LocalDate.now(reloj.withZone(LIMA)) + ".xlsx";
        return ResponseEntity.ok().contentType(XLSX).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(archivo, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(salida.toByteArray());
    }

    /** «Arquitectura de la Libertad» → {@code arquitectura-de-la-libertad}. */
    static String slug(String nombre) {
        String s = Normalizer.normalize(nombre, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "evento" : s;
    }

    @ExceptionHandler(NoDisponible.class)
    public ResponseEntity<?> noDisponible(NoDisponible e) {
        log.info("Exportar contactos: el bot no está disponible ({})", e.getMessage());
        return rechazo(503, "bandeja_no_disponible",
                "Sin conexión con el bot. Las conversaciones siguen guardadas; vuelve a intentarlo en un momento.");
    }

    @ExceptionHandler(CredencialRechazada.class)
    public ResponseEntity<?> credencial(CredencialRechazada e) {
        log.warn("Exportar contactos: el bot rechazó la credencial del CRM ({} {})", e.status, e.codigo);
        return rechazo(502, "bandeja_credencial",
                "El bot no acepta la credencial de la consola. Avisa a quien administra el servidor.");
    }

    private ResponseEntity<?> rechazo(int status, String codigo, String mensaje) {
        return ResponseEntity.status(HttpStatus.valueOf(status)).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.createObjectNode().put("code", codigo).put("message", mensaje));
    }
}
