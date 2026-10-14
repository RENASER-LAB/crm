package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ArchivoRechazadoException;
import com.renaser.crm.renaser_crm.campanas.aplicacion.CampanaBloqueadaException;
import com.renaser.crm.renaser_crm.campanas.aplicacion.CamposInvalidosException;
import com.renaser.crm.renaser_crm.campanas.aplicacion.ConflictoException;
import com.renaser.crm.renaser_crm.campanas.aplicacion.DatoInvalidoException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FondoNoDisponibleException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FaltanDatosException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.MaquetacionCambiada;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorNoDisponibleException;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.campanas.montaje.GuionNoDisponibleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Los errores propios de campañas. Limitado a este paquete y por delante del manejador global: lo
 * que no se trata aquí (404, 400, 409 de dominio) sigue cayendo en {@code ManejadorDeErrores}, con
 * las mismas palabras que el resto de la consola.
 */
@RestControllerAdvice(basePackages = "com.renaser.crm.renaser_crm.campanas")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorCampanas {

    private static final Logger log = LoggerFactory.getLogger(ManejadorCampanas.class);

    /** 413 si pesa más de 5 MB; 415 si no es HTML. La variante no cambia. */
    @ExceptionHandler(ArchivoRechazadoException.class)
    public ProblemDetail archivoRechazado(ArchivoRechazadoException e) {
        return ProblemDetail.forStatusAndDetail(
                e.demasiadoGrande() ? HttpStatus.CONTENT_TOO_LARGE : HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.getMessage());
    }

    /** 502: S3 (o el disco) no respondió. Nada cambió en la base. */
    @ExceptionHandler(AlmacenLandings.AlmacenNoDisponibleException.class)
    public ProblemDetail almacen(AlmacenLandings.AlmacenNoDisponibleException e) {
        log.warn("Almacén de landings no disponible: {}", e.toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "El almacén de archivos no respondió. No se cambió nada; vuelve a intentarlo en un momento");
    }

    /** 409 con {@code motivos}: la consola explica cada uno en lenguaje llano. */
    @ExceptionHandler(CampanaBloqueadaException.class)
    public ResponseEntity<ProblemDetail> bloqueada(CampanaBloqueadaException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Todavía no se puede aprobar esta variante");
        problema.setProperty("motivos", e.motivos().stream().map(Enum::name).toList());
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
    }

    /** 422 del flyer: a la campaña le faltan datos para generar; se dice cuáles ({@code FaltanDatos}). */
    @ExceptionHandler(FaltanDatosException.class)
    public ProblemDetail faltanDatos(FaltanDatosException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problema.setProperty("faltan", e.faltan().stream().map(Enum::name).toList());
        return problema;
    }

    /** 422 del flyer: el contenido no cumple FR-002; se dice cada campo que falla y por qué. */
    @ExceptionHandler(ContenidoFlyer.Invalido.class)
    public ProblemDetail contenidoInvalido(ContenidoFlyer.Invalido e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problema.setProperty("fallas", e.fallas());
        return problema;
    }

    /**
     * 409 de la maquetación (specs/005, R4): otra persona guardó desde que se abrió. Lleva la vigente
     * en {@code actual}, para que la consola ofrezca «Cargar la suya» o «Quedarme con la mía».
     */
    @ExceptionHandler(MaquetacionCambiada.class)
    public ResponseEntity<ProblemDetail> maquetacionCambiada(MaquetacionCambiada e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problema.setTitle("La maquetación cambió");
        problema.setProperty("actual", e.actual());
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
    }

    /** 503 del fondo: el servicio de imágenes está apagado o no respondió ({@code NoDisponible}, FR-022). */
    @ExceptionHandler(FondoNoDisponibleException.class)
    public ProblemDetail fondoNoDisponible(FondoNoDisponibleException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        problema.setProperty("motivo", e.motivo());
        return problema;
    }

    /** 503 del flyer: la IA no escribió; la consola ofrece escribir a mano ({@code NoDisponible}). */
    @ExceptionHandler(RedactorNoDisponibleException.class)
    public ProblemDetail redactorNoDisponible(RedactorNoDisponibleException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        problema.setProperty("motivo", e.motivo());
        return problema;
    }

    /** 422 {@code campos}: cada mensaje va junto a su campo (specs/011, escenario 2.5). */
    @ExceptionHandler(CamposInvalidosException.class)
    public ProblemDetail camposInvalidos(CamposInvalidosException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problema.setProperty("campos", e.campos());
        return problema;
    }

    /** 409 con {@code codigo} (y lo que lo acompañe): la consola decide qué ofrecer según el código. */
    @ExceptionHandler(ConflictoException.class)
    public ResponseEntity<ProblemDetail> conflicto(ConflictoException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problema.setProperty("codigo", e.codigo());
        e.extra().forEach(problema::setProperty);
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
    }

    /** 409: otra persona guardó la misma campaña entre la lectura y el guardado (specs/011, Q17). */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> versionObsoleta(ObjectOptimisticLockingFailureException e) {
        return conflicto(new ConflictoException("version_obsoleta",
                "Otra persona cambió esta campaña. Recarga para ver sus cambios."));
    }

    @ExceptionHandler(DatoInvalidoException.class)
    public ProblemDetail datoInvalido(DatoInvalidoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler(GuionNoDisponibleException.class)
    public ProblemDetail sinGuion(GuionNoDisponibleException e) {
        log.error(e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }
}
