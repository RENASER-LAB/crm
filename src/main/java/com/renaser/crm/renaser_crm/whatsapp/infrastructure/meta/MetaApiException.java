package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

/**
 * Error del proveedor, ya clasificado.
 *
 * <p>La distinción importa: un {@code transitorio} (5xx, 429, timeout de red) merece un
 * reintento acotado; un permanente (400, plantilla no aprobada, destinatario inválido) no se
 * reintenta nunca — reintentar un 4xx a ciegas es como se quema un número.
 *
 * <p>El mensaje <b>nunca</b> incluye el token ni el cuerpo completo de la petición.
 */
public class MetaApiException extends RuntimeException {

    private final boolean transitorio;
    private final int httpStatus;

    public MetaApiException(String mensaje, int httpStatus, boolean transitorio) {
        super(mensaje);
        this.httpStatus = httpStatus;
        this.transitorio = transitorio;
    }

    public MetaApiException(String mensaje, Throwable causa, boolean transitorio) {
        super(mensaje, causa);
        this.httpStatus = 0;
        this.transitorio = transitorio;
    }

    public boolean esTransitorio() {
        return transitorio;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
