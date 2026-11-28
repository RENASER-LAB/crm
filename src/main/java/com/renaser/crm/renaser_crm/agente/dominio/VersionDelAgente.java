package com.renaser.crm.renaser_crm.agente.dominio;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Una versión de las instrucciones y los textos del agente de una marca. Nunca se edita ni se borra: «volver a la versión N» crea otra versión
 * que es copia de la N ({@code restauradaDe}).
 */
public record VersionDelAgente(UUID id, UUID marcaId, int version, String instrucciones, Map<String, String> textos, Integer restauradaDe,
                               String creadaPor, Instant creadaEn) {

    public static final int INSTRUCCIONES_MAXIMO = 12000;
}
