package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.ArrayList;
import java.util.List;

/**
 * Qué campo del formulario de diseño es cada dato del registro, sin pedirle a diseño ids concretos.
 * Cada campo es un selector CSS de documento ({@code document.querySelector}); {@code null} si no
 * se encontró.
 *
 * <p>Lo usan la revisión (qué falta: bloquea) y el montaje (va en la configuración de
 * {@code registro.js}, que ya no busca {@code #fullname}/{@code #phone} a ciegas).
 *
 * @param formulario el {@code <form>} que tiene el teléfono
 * @param nombre     nombre, o nombre completo si no hay campo de apellido
 * @param apellido   opcional: si está, el registro manda «nombre apellido»
 * @param correo     opcional: el CRM no lo exige
 * @param sesion     el selector de sesión o el grupo de radios; {@code null} sin él
 * @param envio      el botón que envía; los demás botones del formulario (p. ej. «Siguiente»)
 *                   quedan para diseño
 * @param opciones   etiquetas visibles de las sesiones, en el orden del HTML
 */
public record FormularioDetectado(String formulario, String nombre, String apellido, String correo,
                                  String telefono, Sesion sesion, String envio, List<String> opciones) {

    public FormularioDetectado {
        opciones = opciones == null ? List.of() : List.copyOf(opciones);
    }

    /** {@code SELECT}: un {@code <select>}. {@code RADIO}: un grupo de radios con el mismo {@code name}. */
    public record Sesion(String tipo, String selector) {
    }

    public static final FormularioDetectado VACIO =
            new FormularioDetectado(null, null, null, null, null, null, null, List.of());

    public boolean hayFormulario() {
        return formulario != null;
    }

    /**
     * Lo imprescindible para registrar a alguien, con el nombre del dato tal como lo lee una
     * persona en la revisión. La sesión solo falta si la campaña no tiene día: con día, el
     * registro va a ese día sin preguntar.
     */
    public List<String> faltantes(boolean campanaConDia) {
        List<String> faltan = new ArrayList<>();
        if (formulario == null) {
            faltan.add("formulario");
        }
        if (nombre == null) {
            faltan.add("nombre");
        }
        if (telefono == null) {
            faltan.add("teléfono / WhatsApp");
        }
        if (sesion == null && !campanaConDia) {
            faltan.add("sesión (fecha)");
        }
        return faltan;
    }
}
