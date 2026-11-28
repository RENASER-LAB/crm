package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.ErrorIntegracion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {IntegracionConversacionController.class, IntegracionMaterialController.class, IntegracionAgendaController.class, IntegracionAgenteController.class,
        IntegracionGruposController.class, IntegracionLeccionesController.class, IntegracionTestimoniosController.class})
public class IntegracionConversacionErrores {
    @ExceptionHandler(ErrorIntegracion.class)
    public ResponseEntity<?> error(ErrorIntegracion e) {
        var cuerpo = new java.util.LinkedHashMap<String, Object>(Map.of("code", e.code, "message", "No se pudo aplicar la solicitud: " + e.code,
                "correlation_id", Uuid7.nuevo().toString(), "retryable", e.status == 503));
        // El bot lee «codigo» (y «cita» en ya_tiene_cita); «code» es el nombre del contrato de siempre.
        cuerpo.put("codigo", e.code);
        if (e.detalle != null) cuerpo.putAll(e.detalle);
        return ResponseEntity.status(e.status).body(cuerpo);
    }
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<?> persistencia(DataAccessException e) {
        org.slf4j.LoggerFactory.getLogger(IntegracionConversacionErrores.class)
                .warn("conversacion.persistencia_no_disponible causa={}", e.toString());
        return error(new ErrorIntegracion(503, "persistencia_no_disponible"));
    }
    @ExceptionHandler({MissingRequestHeaderException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<?> contrato(Exception e) {
        return error(new ErrorIntegracion(422, "parametro_requerido_o_invalido"));
    }
}
