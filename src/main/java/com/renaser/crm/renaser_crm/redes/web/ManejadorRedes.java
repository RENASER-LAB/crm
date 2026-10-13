package com.renaser.crm.renaser_crm.redes.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;

/**
 * Los fallos de Meta y de TikTok, en la API de Redes sociales (specs/006, research R5; {@code ProblemaRedes}
 * y {@code ProblemaTiktok} del contrato). Limitado a este módulo y por delante del manejador global: el 400
 * y el 404 siguen en {@code ManejadorDeErrores}, con las mismas palabras que el resto de la consola.
 *
 * <p>Meta:
 * <ul>
 *   <li>503 si falta la clave ({@code SIN_CLAVE}) o Meta dice que no vale ({@code CLAVE_INVALIDA});</li>
 *   <li>502 si Meta no respondió ({@code META_NO_DISPONIBLE});</li>
 *   <li>404 si la publicación ya no existe o la clave ya no puede leerla ({@code PUBLICACION_NO_EXISTE},
 *       specs/008, research R7). No es un fallo de Meta: nunca se responde con una copia.</li>
 * </ul>
 * El mensaje ya viene sin la clave: el lector la borra antes de crear la excepción.
 *
 * <p>TikTok (specs/007, T021):
 * <ul>
 *   <li>503 sin la app configurada ({@code SIN_APP});</li>
 *   <li>409 sin cuenta conectada ({@code SIN_CONEXION}) o si hay que reconectarla ({@code RECONECTAR});</li>
 *   <li>502 si TikTok no respondió ({@code TIKTOK_NO_DISPONIBLE}) o limitó las llamadas
 *       ({@code LIMITE_DE_LLAMADAS}).</li>
 * </ul>
 * El {@code detail} es el mensaje de {@link FalloTiktok}, que siempre es un texto fijo para la persona: ni
 * secretos, ni permisos, ni el texto de error de TikTok. El código y el {@code log_id} de TikTok tampoco
 * van a la respuesta: se quedan en el registro del servidor.
 */
@RestControllerAdvice(basePackages = "com.renaser.crm.renaser_crm.redes")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorRedes {

    @ExceptionHandler(FalloMeta.class)
    public ResponseEntity<ProblemDetail> falloMeta(FalloMeta e) {
        HttpStatus estado = e instanceof FalloMeta.NoDisponible ? HttpStatus.BAD_GATEWAY : HttpStatus.SERVICE_UNAVAILABLE;
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(estado, e.getMessage());
        problema.setTitle(e instanceof FalloMeta.NoDisponible ? "Meta no respondió" : "La clave de Meta no sirve");
        problema.setProperty("codigo", e.codigo());
        return ResponseEntity.status(estado).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
    }

    @ExceptionHandler(FalloTiktok.class)
    public ResponseEntity<ProblemDetail> falloTiktok(FalloTiktok e) {
        HttpStatus estado = switch (e) {
            case FalloTiktok.SinApp _ -> HttpStatus.SERVICE_UNAVAILABLE;
            case FalloTiktok.SinConexion _ -> HttpStatus.CONFLICT;
            case FalloTiktok.Reconectar _ -> HttpStatus.CONFLICT;
            case FalloTiktok.NoDisponible _ -> HttpStatus.BAD_GATEWAY;
            case FalloTiktok.LimiteDeLlamadas _ -> HttpStatus.BAD_GATEWAY;
        };
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(estado, e.getMessage());
        problema.setTitle(switch (e) {
            case FalloTiktok.SinApp _ -> "TikTok no está disponible todavía";
            case FalloTiktok.SinConexion _ -> "TikTok no está conectado";
            case FalloTiktok.Reconectar _ -> "Hay que reconectar TikTok";
            case FalloTiktok.NoDisponible _ -> "TikTok no respondió";
            case FalloTiktok.LimiteDeLlamadas _ -> "TikTok limitó las llamadas";
        });
        problema.setProperty("codigo", e.codigo());
        return ResponseEntity.status(estado).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
    }

    @ExceptionHandler(PublicacionNoExiste.class)
    public ResponseEntity<ProblemDetail> publicacionNoExiste(PublicacionNoExiste e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problema.setTitle("La publicación no existe");
        problema.setProperty("codigo", e.codigo());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
    }
}
