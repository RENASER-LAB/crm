package com.renaser.crm.renaser_crm.grupos;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Los errores de los grupos de WhatsApp, con las palabras de la consola. */
@RestControllerAdvice(basePackages = "com.renaser.crm.renaser_crm.grupos")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorGrupos {

    /** 422 {@code ErroresPorCampo}: un mensaje por campo; la consola lo pone junto a cada uno. */
    @ExceptionHandler(GestionGrupos.GrupoInvalido.class)
    public ProblemDetail invalido(GestionGrupos.GrupoInvalido e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problema.setProperty("campos", e.campos());
        return problema;
    }

    /** 409 con {@code code} ({@code revision_obsoleta}, {@code clave_reutilizada}) y el grupo vigente. */
    @ExceptionHandler(GestionGrupos.GrupoEnConflicto.class)
    public ProblemDetail conflicto(GestionGrupos.GrupoEnConflicto e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problema.setProperty("code", e.codigo());
        if (e.actual() != null) problema.setProperty("actual", e.actual());
        return problema;
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ProblemDetail sinClave(MissingRequestHeaderException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Falta la cabecera " + e.getHeaderName() + ": la consola la manda sola; recarga la página.");
    }
}
