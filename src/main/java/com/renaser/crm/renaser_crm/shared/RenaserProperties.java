package com.renaser.crm.renaser_crm.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración propia bajo el prefijo {@code renaser} (ver {@code application.yaml}).
 */
@ConfigurationProperties(prefix = "renaser")
public record RenaserProperties(String zonaHoraria, Vault vault, Ticket ticket, Seed seed) {

    public RenaserProperties {
        zonaHoraria = zonaHoraria == null || zonaHoraria.isBlank() ? "America/Lima" : zonaHoraria;
        vault = vault == null ? new Vault(null) : vault;
        ticket = ticket == null ? new Ticket(null, null, null) : ticket;
        seed = seed == null ? new Seed(false, null) : seed;
    }

    /** Raíz del vault en disco. */
    public record Vault(String path) {
        public Vault {
            path = path == null || path.isBlank() ? "./vault" : path;
        }
    }

    /**
     * Claves Ed25519 del ticket, en base64 (PKCS#8 la privada, X.509 la pública). Si faltan y el
     * perfil es {@code dev} o {@code test}, se genera un par y se persiste en {@code devKeyFile}.
     */
    public record Ticket(String privateKey, String publicKey, String devKeyFile) {
        public Ticket {
            devKeyFile = devKeyFile == null || devKeyFile.isBlank()
                    ? ".keys/dev-ed25519.json" : devKeyFile;
        }

        public boolean tieneClaves() {
            return privateKey != null && !privateKey.isBlank()
                    && publicKey != null && !publicKey.isBlank();
        }
    }

    /** Sembrado del perfil dev: evento demo + 3 asistentes, idempotente. */
    public record Seed(boolean enabled, String slug) {
        public Seed {
            slug = slug == null || slug.isBlank() ? "demo" : slug;
        }
    }
}
