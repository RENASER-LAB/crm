package com.renaser.crm.renaser_crm.shared;

/**
 * Un rechazo de negocio que la API contesta con su estado y un {@code code} estable ({@code {code, message}}), para
 * que la consola decida qué decir sin leer el texto. Lo usan los números de WhatsApp de un evento
 * ({@code evento_sin_numeros}, {@code numero_desconocido}) y la conexión con el bot ({@code bot_no_disponible}).
 */
public class RechazoConCodigoException extends RuntimeException {

    private final int estado;
    private final String codigo;

    public RechazoConCodigoException(int estado, String codigo, String mensaje) {
        super(mensaje);
        this.estado = estado;
        this.codigo = codigo;
    }

    public int getEstado() {
        return estado;
    }

    public String getCodigo() {
        return codigo;
    }
}
