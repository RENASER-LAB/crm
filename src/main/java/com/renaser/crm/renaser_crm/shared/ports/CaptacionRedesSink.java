package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Lo que se sabe de quien llegó desde una publicación en redes (Facebook, Instagram o TikTok):
 * de qué red vino y de dónde es. El nombre va por {@link InteresadosSink}, como siempre.
 *
 * <p>Implementa {@code contactos}: la red y la ciudad quedan como etiquetas y nota del contacto,
 * por teléfono, y el equipo las ve en la ficha y puede filtrar por ellas.
 *
 * <p><b>Nunca falla hacia fuera.</b> Es un apunte para el equipo: si la base se queja, se registra
 * en el log y la respuesta a la persona sale igual.
 */
public interface CaptacionRedesSink {

    /** @param red «instagram», «facebook» o «tiktok» */
    void red(String telefono, String red);

    /** @param ciudad tal como la escribió la persona */
    void ciudad(String telefono, String ciudad);

    /** Para pruebas y para el bot armado a mano: no guarda nada. */
    CaptacionRedesSink NINGUNO = new CaptacionRedesSink() {
        @Override
        public void red(String telefono, String red) {
        }

        @Override
        public void ciudad(String telefono, String ciudad) {
        }
    };
}
