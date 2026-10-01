package com.renaser.crm.renaser_crm.whatsapp.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.renaser.crm.renaser_crm.whatsapp.plantillas.PlantillasMeta;

/**
 * Los errores de hablar con Meta por las plantillas. Lo demás (422 de validación, 409 de nombre
 * repetido) cae en el manejador global.
 */
@RestControllerAdvice(basePackages = "com.renaser.crm.renaser_crm.whatsapp.web")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorPlantillas {

    private static final Logger log = LoggerFactory.getLogger(ManejadorPlantillas.class);

    /** Meta la rechazó en el acto: 422 con su motivo. */
    @ExceptionHandler(PlantillasMeta.PlantillaRechazadaPorMetaException.class)
    public ProblemDetail rechazada(PlantillasMeta.PlantillaRechazadaPorMetaException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    /** Meta no respondió o no aceptó la credencial: 502, nada cambió en la base. */
    @ExceptionHandler(PlantillasMeta.MetaNoDisponibleException.class)
    public ProblemDetail sinMeta(PlantillasMeta.MetaNoDisponibleException e) {
        log.warn("plantillas.meta_no_disponible detalle={}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, e.getMessage());
    }
}
