package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;

/** Una página de conversaciones, con el total para que la vista sepa si hay más. */
public record ConversacionPage(List<ConversacionResumen> items, long total) {
}
