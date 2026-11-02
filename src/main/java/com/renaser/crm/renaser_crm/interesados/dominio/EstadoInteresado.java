package com.renaser.crm.renaser_crm.interesados.dominio;

/** En qué va un interesado. Solo {@link #ESPERANDO} puede salir en un mensaje. */
public enum EstadoInteresado {
    ESPERANDO, OFRECIDO, INSCRITO, DESCARTADO, RETIRADO, SUPRIMIDO, VENCIDO;

    /** La persona volvió a llenar la landing: puede volver a esperar lo que se retiró o venció sin ofrecerse. */
    public boolean reabreAlVolver() {
        return this == RETIRADO || this == VENCIDO;
    }
}
