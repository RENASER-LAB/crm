package com.renaser.crm.renaser_crm.shared.ports;

/**
 * La inscripción de prueba del paso 6 de una landing (specs/033): {@code intake} pregunta si la marca que trae un
 * registro es una prueba vigente y, si lo es, el registro no crea a nadie ni manda nada ({@code campanas} lo
 * implementa).
 */
public interface PruebasDeLanding {

    /**
     * Anota la prueba si la marca es vigente y de la landing {@code codigo}.
     *
     * @param marca   la marca que trajo el registro ({@code prueba} del cuerpo)
     * @param codigo  el código de la variante ({@code origen.campana}); puede faltar
     * @param dominio el dominio de la página desde la que llegó (la cabecera {@code Origin}), si vino
     * @return {@code true} si era una prueba vigente y quedó anotada: el registro no sigue
     */
    boolean recibir(String marca, String codigo, String dominio);

    /** Sin el módulo de campañas: ninguna marca vale y el registro sigue como siempre. */
    PruebasDeLanding NINGUNA = (marca, codigo, dominio) -> false;
}
