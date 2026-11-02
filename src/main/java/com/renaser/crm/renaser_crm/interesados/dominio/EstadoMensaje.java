package com.renaser.crm.renaser_crm.interesados.dominio;

/** Estado de un {@link InteresMensaje}. PENDIENTE se reintenta hasta que el bot contesta o pasan 2 horas. */
public enum EstadoMensaje {
    PENDIENTE, ENVIADO, OMITIDO, SUPRIMIDO, RECHAZADO, VENCIDO
}
