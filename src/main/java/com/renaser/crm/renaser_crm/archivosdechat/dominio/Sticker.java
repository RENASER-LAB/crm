package com.renaser.crm.renaser_crm.archivosdechat.dominio;

import java.time.Instant;
import java.util.UUID;

/** Una fila de {@code crm.sticker}: uno de los stickers del equipo. */
public record Sticker(UUID id, String huella, String clave, long bytes, boolean animado, Instant guardadoEn, Instant quitadoEn) { }
