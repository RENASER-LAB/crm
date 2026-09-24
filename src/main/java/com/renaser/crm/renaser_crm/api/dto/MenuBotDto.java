package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;

/** @param porDefecto nadie lo guardó todavía: es el que trae el CRM */
public record MenuBotDto(String saludo, List<BotonBot> opciones, boolean porDefecto) {
}
