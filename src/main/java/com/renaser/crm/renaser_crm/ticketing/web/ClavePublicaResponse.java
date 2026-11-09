package com.renaser.crm.renaser_crm.ticketing.web;

/** {@code GET /api/checkin/clave-publica}: lo que el escáner de P3 usa para verificar sin red. */
public record ClavePublicaResponse(String alg, String publicKey) {
}
