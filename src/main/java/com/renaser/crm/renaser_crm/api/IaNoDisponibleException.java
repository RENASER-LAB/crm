package com.renaser.crm.renaser_crm.api;

/**
 * El asistente del equipo no contestó (caído, sin clave, timeout o respuesta fuera del contrato).
 * {@link ManejadorDeErrores} lo traduce a un {@code 503} con un mensaje para la persona, nunca a
 * un 500: no es un error del CRM, y la consola sigue sirviendo sin la IA.
 */
public class IaNoDisponibleException extends RuntimeException {

    public IaNoDisponibleException(String mensaje) {
        super(mensaje);
    }
}
