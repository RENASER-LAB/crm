package com.renaser.crm.renaser_crm.redes.automatizacion.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ErroresRedes;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/** Los errores de las automatizaciones, con las palabras de la consola: sin trazas, sin tokens. */
@RestControllerAdvice(basePackages = "com.renaser.crm.renaser_crm.redes.automatizacion.web")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorAutomatizacion {

    /** 422 {@code ErroresPorCampo}: un mensaje por campo. */
    @ExceptionHandler(ErroresRedes.Invalido.class)
    public ProblemDetail invalido(ErroresRedes.Invalido e) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        p.setProperty("campos", e.campos());
        return p;
    }

    @ExceptionHandler(ErroresRedes.Conflicto.class)
    public ProblemDetail conflicto(ErroresRedes.Conflicto e) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        p.setProperty("code", e.codigo());
        return p;
    }

    @ExceptionHandler(ErroresRedes.NoAutorizado.class)
    public ProblemDetail noAutorizado(ErroresRedes.NoAutorizado e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(e.estado()), e.getMessage());
    }

    @ExceptionHandler(ErroresRedes.NoDisponible.class)
    public ProblemDetail noDisponible(ErroresRedes.NoDisponible e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    public ProblemDetail noExiste(RecursoNoEncontradoException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ProblemDetail sinClave(MissingRequestHeaderException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Falta la cabecera " + e.getHeaderName() + ": la consola la manda sola; recarga la página.");
    }
}
