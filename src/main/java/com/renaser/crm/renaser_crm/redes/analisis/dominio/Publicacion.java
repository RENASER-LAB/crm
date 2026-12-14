package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.time.Instant;

/**
 * Una publicación leída de Meta, con sus últimas cifras.
 *
 * @param texto    completo: lo necesita la IA; la consola solo muestra la primera línea
 * @param imagen   URL de la portada o de la imagen, si Meta la dio
 * @param yaNoEsta si ya no salió en la última lectura completa de su cuenta: se queda con sus últimas cifras
 */
public record Publicacion(String id, TipoDePublicacion tipo, Instant publicadaEn, String texto, String enlace,
                          String imagen, Cifras cifras, boolean yaNoEsta) {

    public Formato formato() {
        return tipo.formato();
    }

    public String primeraLinea() {
        if (texto == null) return "";
        String linea = texto.strip().split("\\R", 2)[0];
        return linea.length() > 120 ? linea.substring(0, 120) : linea;
    }
}
