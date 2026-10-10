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

/**
 * Los fallos de Meta, en la API de Redes sociales (specs/006, research R5; {@code ProblemaRedes} del
 * contrato). Limitado a este módulo y por delante del manejador global: el 400 y el 404 siguen en
 * {@code ManejadorDeErrores}, con las mismas palabras que el resto de la consola.
 *
 * <ul>
 *   <li>503 si falta la clave ({@code SIN_CLAVE}) o Meta dice que no vale ({@code CLAVE_INVALIDA});</li>
 *   <li>502 si Meta no respondió ({@code META_NO_DISPONIBLE}).</li>
 * </ul>
 *
 * <p>El mensaje ya viene sin la clave: el lector la borra antes de crear la excepción.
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
}
