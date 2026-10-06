package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Quien escribe el texto del flyer (specs/003, T024): {@code POST /agent/redactar-flyer} en
 * agent-service, o un falso en local. <b>Nunca lanza</b>: si no puede, devuelve
 * {@link Resultado#noDisponible} con un motivo, y la consola ofrece escribir a mano (FR-016).
 *
 * <p>Vive en la aplicación y no en la infraestructura, como {@code RevisorIa}: así quien genera no
 * depende de cómo se llega al agente.
 */
public interface RedactorFlyer {

    Resultado redactar(Peticion peticion);

    /**
     * Lo que el redactor necesita (contrato {@code RedactarFlyerRequest}). Los días van como
     * contexto: el redactor no los copia al contenido, porque esas filas las pinta el servidor.
     *
     * @param titularMaxPalabras el techo del formato cuadrado, el más estrecho
     * @param anteriores         titulares ya escritos para esta campaña: no se repiten (FR-009)
     * @param noSirve            versiones marcadas «no sirve», como ejemplo de lo que no hay que repetir
     */
    record Peticion(VersionFlyer.Angulo angulo, Evento evento, List<Dia> dias, Marca marca, String ponente,
                    int titularMaxPalabras, List<Titular> anteriores, List<NoSirve> noSirve) {

        public Peticion {
            dias = dias == null ? List.of() : List.copyOf(dias);
            anteriores = anteriores == null ? List.of() : List.copyOf(anteriores);
            noSirve = noSirve == null ? List.of() : List.copyOf(noSirve);
        }
    }

    /** @param info las entradas de «Lo que el bot sabe»: única fuente para casos y beneficios (FR-005, FR-006) */
    record Evento(String nombre, List<String> info) {

        public Evento {
            info = info == null ? List.of() : List.copyOf(info);
        }
    }

    record Dia(LocalDate fecha, LocalTime inicio, LocalTime fin, String sede) {
    }

    record Marca(String nombre) {
    }

    record Titular(String titular, String titularAcento) {
    }

    record NoSirve(String titular, String titularAcento, String motivo) {
    }

    /**
     * El texto tal como lo devuelve el redactor, todavía sin comprobar. Quien lo recibe lo pasa por
     * {@link #comprobado()}: el agente tiene sus guardas, pero el servidor no se fía.
     */
    record Borrador(String antetitulo, String titular, String titularAcento, String bajada, String pregunta,
                    List<String> etiquetas, List<String> puntos, String accion, String pie, String notaMargen) {

        /** @throws ContenidoFlyer.Invalido si no cumple FR-002 */
        public ContenidoFlyer comprobado() {
            return new ContenidoFlyer(antetitulo, titular, titularAcento, bajada, pregunta, etiquetas, puntos, accion,
                    pie, notaMargen);
        }
    }

    /**
     * Lo que gastó la llamada, leído de {@code usage_metadata}. Cada número es {@code null} si el
     * proveedor no lo informó.
     *
     * @param modelo sin el proveedor ({@code deepseek-flash}): la clave de su tarifa en el CRM
     */
    record Uso(String modelo, Integer tokensEntrada, Integer tokensEntradaCache, Integer tokensSalida) {
    }

    /**
     * @param motivo        por qué no hay texto ({@code tiempo_agotado}, «agente no disponible»…), solo si no está disponible
     * @param sinCaso       «El caso» no encontró ningún caso verificable en la información del evento (FR-006)
     * @param titularSobra  palabras de más que quedaron tras dos intentos de acortar (FR-008)
     * @param uso           {@code null} si no se informó: el costo quedará como desconocido, nunca 0
     * @param llegoAlAgente la petición llegó al agente, aunque no contestara a tiempo: pudo gastar, así que
     *                      el uso se registra aunque no diga cuánto (FR-031, SC-006). {@code false} solo si
     *                      ni siquiera se pudo conectar: entonces no hubo gasto y registrarlo sería inventarlo
     */
    record Resultado(boolean disponible, String motivo, Borrador borrador, String fotoIdeal, boolean sinCaso,
                     Integer titularSobra, Uso uso, boolean llegoAlAgente) {

        /** Llegó al agente y no hubo texto: respondió que no, se agotó el tiempo o falló a medias. */
        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, motivo == null || motivo.isBlank() ? "no disponible" : motivo,
                    null, null, false, null, null, true);
        }

        /** Ni siquiera se pudo conectar con el agente: no hubo llamada ni gasto. */
        public static Resultado sinLlamada(String motivo) {
            return new Resultado(false, motivo == null || motivo.isBlank() ? "no disponible" : motivo,
                    null, null, false, null, null, false);
        }
    }
}
