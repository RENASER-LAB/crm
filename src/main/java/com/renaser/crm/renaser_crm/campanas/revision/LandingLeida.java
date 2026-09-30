package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.List;

/**
 * Lo que el revisor necesita de un HTML, sin el HTML: de 900 KB con imágenes en base64 quedan unos
 * pocos KB de texto. Es lo único que viaja al agente.
 *
 * @param fragmentos texto visible, un fragmento por bloque, en orden de aparición
 * @param opciones   etiquetas de las sesiones (selector o radios), sin el «Selecciona…»
 * @param formulario qué campo es cada dato del registro ({@link DetectorCampos})
 */
public record LandingLeida(List<Fragmento> fragmentos, List<String> opciones, FormularioDetectado formulario) {

    public record Fragmento(String ref, String texto) {
    }

    public boolean tieneFormulario() {
        return formulario.hayFormulario();
    }

    public boolean listaParaRegistro() {
        return formulario.faltantes(false).isEmpty() && !opciones.isEmpty();
    }
}
