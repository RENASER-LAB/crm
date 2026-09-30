package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.List;

/**
 * Lo que el revisor necesita de un HTML, sin el HTML: de 900 KB con imágenes en base64 quedan unos
 * pocos KB de texto. Es lo único que viaja al agente.
 *
 * @param fragmentos     texto visible, un fragmento por bloque, en orden de aparición
 * @param opciones       etiquetas del selector de sesión (sin el «Selecciona…»)
 * @param tieneFormulario hay un {@code <form>} con los campos que usa {@code registro.js}
 * @param camposFaltantes ids de campo que {@code registro.js} espera y el HTML no tiene
 */
public record LandingLeida(List<Fragmento> fragmentos, List<String> opciones, boolean tieneFormulario,
                           List<String> camposFaltantes) {

    public record Fragmento(String ref, String texto) {
    }

    public boolean listaParaRegistro() {
        return tieneFormulario && camposFaltantes.isEmpty() && !opciones.isEmpty();
    }
}
