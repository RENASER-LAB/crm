package com.renaser.crm.renaser_crm.shared;

/**
 * La petición se entiende pero incumple una regla de negocio (una plantilla que Meta rechazaría,
 * una plantilla sin aprobar elegida para un paso). La API la traduce a {@code 422} con el motivo en
 * {@code detail}, en palabras de la consola.
 */
public class DatoNoProcesableException extends RuntimeException {

    public DatoNoProcesableException(String mensaje) {
        super(mensaje);
    }
}
