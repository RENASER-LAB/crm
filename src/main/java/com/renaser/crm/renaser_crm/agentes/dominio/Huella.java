package com.renaser.crm.renaser_crm.agentes.dominio;

/** La huella SHA-256 (hexadecimal, 64 caracteres) de un texto: identifica un contexto o un texto final. */
public final class Huella {

    private Huella() {
    }

    public static String sha256(String texto) {
        return com.renaser.crm.renaser_crm.shared.Sha256.sha256(texto);
    }
}
