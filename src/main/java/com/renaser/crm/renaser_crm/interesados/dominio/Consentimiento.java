package com.renaser.crm.renaser_crm.interesados.dominio;

import java.time.Instant;

/** El consentimiento con que se guardó al interesado: texto y versión que aceptó, cuándo y desde qué IP. */
public record Consentimiento(String version, String texto, Instant en, String ip) {
}
