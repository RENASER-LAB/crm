package com.renaser.crm.renaser_crm.devsupport;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotBlank;

/** Configuración de los stand-ins. {@code VAULT_PATH} de {@code .env.example}. */
@ConfigurationProperties(prefix = "renaser.devsupport")
public record DevSupportProperties(@NotBlank String vaultPath) {
}
