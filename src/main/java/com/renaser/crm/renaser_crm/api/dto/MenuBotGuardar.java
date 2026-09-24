package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;

/** Cuerpo de {@code PUT /api/admin/bot/menu}. Los límites los aplica el dominio, con su mensaje. */
public record MenuBotGuardar(String saludo, List<BotonBot> opciones) {
}
