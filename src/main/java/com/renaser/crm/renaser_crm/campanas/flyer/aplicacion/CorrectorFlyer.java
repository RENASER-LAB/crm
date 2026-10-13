package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.util.List;

/**
 * Quien atiende el chat del flyer (specs/003, historia 7, R17, T064): {@code POST /agent/corregir-flyer}
 * en agent-service, o un falso en local. <b>Nunca lanza</b>: si no puede, devuelve
 * {@link Resultado#noDisponible} con un motivo, y la consola ofrece corregir a mano.
 *
 * <p>Como {@link RedactorFlyer}, vive en la aplicación, y reutiliza sus tipos: el evento, los días,
 * la marca, el borrador sin comprobar y el uso.
 */
public interface CorrectorFlyer {

    Resultado corregir(Peticion peticion);

    /**
     * Lo que el corrector necesita (contrato {@code CorregirFlyerRequest}).
     *
     * @param angulo             el de la base: el cambio no lo cambia
     * @param contenido          el de la versión que se ve
     * @param instruccion        lo que escribió la persona, hasta 500 caracteres
     * @param titularMaxPalabras el techo del formato cuadrado, el más estrecho
     */
    record Peticion(VersionFlyer.Angulo angulo, ContenidoFlyer contenido, String fotoIdeal, String instruccion,
                    RedactorFlyer.Evento evento, List<RedactorFlyer.Dia> dias, RedactorFlyer.Marca marca,
                    String ponente, int titularMaxPalabras) {

        public Peticion {
            dias = dias == null ? List.of() : List.copyOf(dias);
        }
    }

    /** Qué hizo con el mensaje: un cambio de texto, una respuesta sin cambio, o algo que no se puede. */
    enum Tipo { CAMBIO, RESPUESTA, NO_PERMITIDO }

    /**
     * @param motivo        por qué no hay respuesta, solo si no está disponible
     * @param respuesta     lo que lee la persona en el chat
     * @param borrador      el texto nuevo, solo con {@link Tipo#CAMBIO}; quien lo recibe lo comprueba
     * @param titularSobra  palabras de más que quedaron tras dos intentos de acortar (FR-008)
     * @param uso           {@code null} si no se informó: el costo quedará como desconocido, nunca 0
     * @param llegoAlAgente como en {@link RedactorFlyer.Resultado}: si la petición llegó, pudo gastar
     */
    record Resultado(boolean disponible, String motivo, Tipo tipo, String respuesta, RedactorFlyer.Borrador borrador,
                     String fotoIdeal, Integer titularSobra, RedactorFlyer.Uso uso, boolean llegoAlAgente) {

        /** Llegó al agente y no hubo respuesta: dijo que no, se agotó el tiempo o falló a medias. */
        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, motivo == null || motivo.isBlank() ? "no disponible" : motivo,
                    null, null, null, null, null, null, true);
        }

        /** Ni siquiera se pudo conectar con el agente: no hubo llamada ni gasto. */
        public static Resultado sinLlamada(String motivo) {
            return new Resultado(false, motivo == null || motivo.isBlank() ? "no disponible" : motivo,
                    null, null, null, null, null, null, false);
        }
    }
}
