package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ErrorCodeResponse;
import com.renaser.crm.renaser_crm.intake.IntakeRechazadoException;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.EventoConDatosException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Traducción de los errores de dominio a los códigos del OpenAPI.
 *
 * <p><b>Nada de entrañas hacia fuera.</b> Cada error previsible tiene aquí su manejador para que la
 * respuesta no caiga en el {@code /error} por defecto, que devuelve la traza completa y nombres de
 * clase internos (y con DevTools en el classpath lo hacía aunque
 * {@code server.error.include-stacktrace} fuese {@code never}). La traza va al log del servidor;
 * al cliente solo el campo y el motivo.
 */
@RestControllerAdvice
public class ManejadorDeErrores {

    private static final Logger log = LoggerFactory.getLogger(ManejadorDeErrores.class);

    /** 422 con un mensaje en llano por campo (spec 044): la consola lo pone junto a cada campo. */
    @ExceptionHandler(com.renaser.crm.renaser_crm.shared.ErroresPorCampoException.class)
    public ProblemDetail erroresPorCampo(com.renaser.crm.renaser_crm.shared.ErroresPorCampoException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problema.setProperty("campos", e.campos());
        return problema;
    }

    /** 409 con su código y lo vigente (spec 044): {@code revision_obsoleta}, {@code clave_reutilizada}… */
    @ExceptionHandler(com.renaser.crm.renaser_crm.shared.ConflictoConActualException.class)
    public ProblemDetail conflictoConActual(com.renaser.crm.renaser_crm.shared.ConflictoConActualException e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problema.setProperty("code", e.codigo());
        if (e.actual() != null) {
            problema.setProperty("actual", e.actual());
        }
        return problema;
    }

    /** {@code 422 {code, message}} — los tres rechazos de negocio del intake. */
    @ExceptionHandler(IntakeRechazadoException.class)
    public ResponseEntity<ErrorCodeResponse> intakeRechazado(IntakeRechazadoException e) {
        log.info("Intake rechazado: {} — {}", e.getCodigo(), e.getMessage());
        return ResponseEntity.unprocessableEntity()
                .body(new ErrorCodeResponse(e.getCodigo(), e.getMessage()));
    }

    @ExceptionHandler(TelefonoInvalidoException.class)
    public ProblemDetail telefonoInvalido(TelefonoInvalidoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail argumentoInvalido(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(OperacionNoPermitidaException.class)
    public ProblemDetail noPermitida(OperacionNoPermitidaException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** {@code 409 {code: "evento_con_datos", message, detalle}}: eliminar un evento con datos de personas (spec 030). */
    @ExceptionHandler(EventoConDatosException.class)
    public ResponseEntity<java.util.Map<String, Object>> eventoConDatos(EventoConDatosException e) {
        log.info("Eliminar evento rechazado: {}", e.getDetalle());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(java.util.Map.of(
                "code", "evento_con_datos", "message", e.getMessage(), "detalle", e.getDetalle()));
    }

    /** {@code 422}: se entiende, pero incumple una regla (p. ej. una plantilla que Meta rechazaría). */
    @ExceptionHandler(DatoNoProcesableException.class)
    public ProblemDetail noProcesable(DatoNoProcesableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    /** {@code {code, message}} con el estado que pidió quien rechazó (números de WhatsApp: 400, 409, 422, 503). */
    @ExceptionHandler(RechazoConCodigoException.class)
    public ResponseEntity<java.util.Map<String, String>> conCodigo(RechazoConCodigoException e) {
        log.info("Rechazo {}: {}", e.getCodigo(), e.getMessage());
        return ResponseEntity.status(e.getEstado())
                .body(java.util.Map.of("code", e.getCodigo(), "message", e.getMessage()));
    }

    /** 502: el almacén de archivos (S3 o disco) no respondió. Nada cambió en la base (spec 038). */
    @ExceptionHandler(com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos.AlmacenNoDisponibleException.class)
    public ResponseEntity<java.util.Map<String, String>> almacenNoDisponible(RuntimeException e) {
        log.warn("Almacén de archivos no disponible: {}", e.toString());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(java.util.Map.of("code", "almacen_no_disponible",
                "message", "El almacén de archivos no respondió. No se cambió nada; vuelve a intentarlo en un momento"));
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    public ProblemDetail noEncontrado(RecursoNoEncontradoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /** La IA de la consola no contestó: 503 con palabras de la consola, no un 500. */
    @ExceptionHandler(IaNoDisponibleException.class)
    public ProblemDetail iaNoDisponible(IaNoDisponibleException e) {
        return problema(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    /** Cuerpo JSON que no pasa {@code @Valid}: se listan los campos, nunca la pila. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail cuerpoInvalido(MethodArgumentNotValidException e) {
        List<String> campos = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + mensaje(f))
                .toList();
        log.info("Petición inválida: {}", campos);
        return problema(HttpStatus.BAD_REQUEST, "Datos inválidos — " + String.join("; ", campos));
    }

    /** Validación de parámetros de método (elementos de una lista, {@code @RequestParam}). */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail parametrosInvalidos(HandlerMethodValidationException e) {
        List<String> motivos = e.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .filter(m -> m != null && !m.isBlank())
                .distinct()
                .toList();
        log.info("Parámetros inválidos: {}", motivos);
        return problema(HttpStatus.BAD_REQUEST, "Datos inválidos — " + String.join("; ", motivos));
    }

    /** JSON ilegible o ausente: el detalle nunca incluye el parser ni la clase destino. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail jsonIlegible(HttpMessageNotReadableException e) {
        log.info("Cuerpo JSON ilegible: {}", e.getMostSpecificCause().getMessage());
        return problema(HttpStatus.BAD_REQUEST,
                "El cuerpo de la petición no es un JSON válido para este endpoint");
    }

    /** {@code ?estado=LOQUESEA} o un UUID mal escrito: se nombra el parámetro, no la clase Java. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail parametroMalTipado(MethodArgumentTypeMismatchException e) {
        String valores = valoresAdmitidos(e);
        return problema(HttpStatus.BAD_REQUEST, "Valor inválido para el parámetro '" + e.getName()
                + "'" + (valores.isEmpty() ? "" : ". Valores admitidos: " + valores));
    }

    /**
     * Un archivo más grande de lo que el servidor acepta ({@code spring.servlet.multipart}, 8 MB).
     * Llega antes de saber a qué controlador iba, así que solo lo ve este manejador, que no está
     * limitado a un paquete. Cada pantalla explica después su propio máximo.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail archivoDemasiadoGrande(MaxUploadSizeExceededException e) {
        log.info("Subida rechazada por tamaño: {}", e.getMessage());
        return problema(HttpStatus.CONTENT_TOO_LARGE, "El archivo es demasiado grande: el servidor acepta hasta 8 MB");
    }

    /**
     * Choque con una restricción de la base (clave ajena, unicidad) que no venía por un camino ya
     * traducido. Al cliente le llega un 409 limpio; la causa completa queda en el log.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail conflictoDeDatos(DataIntegrityViolationException e) {
        log.error("Violación de integridad no prevista", e);
        return problema(HttpStatus.CONFLICT,
                "La operación choca con el estado actual de los datos");
    }

    private static ProblemDetail problema(HttpStatus estado, String detalle) {
        return ProblemDetail.forStatusAndDetail(estado, detalle);
    }

    private static String mensaje(FieldError error) {
        return error.getDefaultMessage() == null ? "valor inválido" : error.getDefaultMessage();
    }

    /** Solo para enums: los valores del contrato ayudan a P3 sin revelar el paquete Java. */
    private static String valoresAdmitidos(MethodArgumentTypeMismatchException e) {
        Class<?> tipo = e.getRequiredType();
        return tipo == null || !tipo.isEnum()
                ? ""
                : Stream.of(tipo.getEnumConstants()).map(String::valueOf)
                        .reduce((a, b) -> a + ", " + b).orElse("");
    }
}
