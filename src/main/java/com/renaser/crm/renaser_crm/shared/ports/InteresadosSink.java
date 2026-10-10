package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Anotar a alguien que escribió o preguntó y todavía no está inscrito: un interesado.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}). Lo llaman {@code intake} (la inscripción por
 * WhatsApp) y <b>P1</b> {@code agentclient} (el menú del bot), cada uno cuando la persona hace
 * algo que dice cuánto le interesa.
 *
 * <p><b>Nunca falla hacia fuera.</b> Anotar un interesado es un apunte para el equipo: si la base
 * se queja, se pierde el apunte y se registra en el log, pero la respuesta a la persona sale
 * igual. Por eso ninguna implementación debe lanzar.
 *
 * <p><b>Idempotente y solo sube.</b> Llamarlo dos veces con lo mismo deja una fila; una
 * temperatura menor que la guardada no la baja (quien dio su nombre y luego escribe «hola» sigue
 * caliente). Cada llamada actualiza el último contacto.
 *
 * <p>Quien ya es asistente de ese evento no es interesado: la llamada no hace nada.
 */
public interface InteresadosSink {

    /** Tocó un evento en el menú del bot («Próximos eventos», «Inscribirme»…). */
    String ORIGEN_MENU = "MENU";
    /** Empezó la inscripción por WhatsApp y no la terminó (todavía). */
    String ORIGEN_INSCRIPCION_A_MEDIAS = "INSCRIPCION_A_MEDIAS";
    /** Escribió o preguntó algo, sin elegir nada concreto. */
    String ORIGEN_CONSULTA = "CONSULTA";
    /** Llegó desde una publicación de Facebook, Instagram o TikTok y dejó sus datos al bot. */
    String ORIGEN_REDES = "REDES";

    /**
     * @param telefono     como llega; se normaliza dentro (uno inválido se ignora)
     * @param eventoIdONull el evento por el que se interesó, o null si solo escribió
     * @param origen       uno de los {@code ORIGEN_*}
     * @param temperatura  cuánto le interesa, a juzgar por lo que hizo
     */
    default void registrar(String telefono, UUID eventoIdONull, String origen, Temperatura temperatura) {
        registrar(telefono, eventoIdONull, origen, temperatura, null);
    }

    /** Igual, y además guarda cómo se llama si lo dijo (null deja el que hubiera). */
    void registrar(String telefono, UUID eventoIdONull, String origen, Temperatura temperatura, String nombre);

    /**
     * Igual, y además de qué campaña y variante vino (el enlace {@code (c:…)} de WhatsApp, V17). Es
     * lo que permite al bot, la próxima vez que escriba sin el código, llevarla por la ruta de esa
     * campaña. Null en ambos deja lo que hubiera.
     *
     * <p>Por defecto ignora la campaña: una implementación anterior a V17 sigue funcionando igual.
     */
    default void registrar(String telefono, UUID eventoIdONull, String origen, Temperatura temperatura,
                           String nombre, UUID campanaId, UUID varianteId) {
        registrar(telefono, eventoIdONull, origen, temperatura, nombre);
    }

    /**
     * La persona dijo que no quiere que guardemos sus datos (respondió «NO» al consentimiento):
     * se borra lo que se anotó de ella para ese evento.
     */
    void descartar(String telefono, UUID eventoIdONull);

    /** En orden: cada una vale más que la anterior. */
    enum Temperatura {
        /** Escribió, sin elegir nada. */
        FRIO,
        /** Eligió un evento o empezó a inscribirse. */
        TIBIO,
        /** Dio su nombre para inscribirse: le falta un paso. */
        CALIENTE;

        public Temperatura maxima(Temperatura otra) {
            return otra == null || compareTo(otra) >= 0 ? this : otra;
        }
    }
}
