package com.renaser.crm.renaser_crm.agente.dominio;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Una versión de un documento del segundo cerebro (spec 043, FR-24): lo que el documento decía en esa revisión y quién lo guardó. Nunca se
 * edita ni se borra: «volver a la versión N» crea otra revisión que es copia de la N ({@code restauradaDe}).
 */
public record VersionDeDocumento(UUID id, UUID docId, int version, String titulo, String texto, List<String> palabras, boolean siempre,
                                 boolean activo, Integer restauradaDe, String creadaPor, Instant creadaEn) {
}
