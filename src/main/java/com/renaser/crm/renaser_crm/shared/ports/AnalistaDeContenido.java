package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * El analista de contenido del {@code agent-service} (spec 050): dice qué tienen en común las publicaciones que mejor y peor
 * funcionaron de una cuenta, a partir de su texto, de cifras que el CRM ya calculó y de su imagen. Espejo de
 * {@code POST /agent/analisis-contenido} (specs/Draft/050-analisis-videos-flyers/contracts/agente.md).
 *
 * <p>Lo implementa {@code agentclient/} (HTTP, o un falso en {@code dev}). <b>Nunca lanza</b>: si el agente no responde,
 * devuelve {@link Resultado#noDisponible(String)} con el motivo. Puede tardar minutos: quien llama lo hace desde un trabajo en
 * segundo plano. Solo usa la suscripción de ChatGPT, nunca una clave pagada; la IA no recibe la clave de Meta ni datos de personas.
 */
public interface AnalistaDeContenido {

    Resultado analizar(Peticion peticion);

    /** @param tipo {@code image/jpeg}, {@code image/png} o {@code image/webp}; {@code base64} sin saltos de línea */
    record Imagen(String tipo, String base64) {
    }

    /**
     * @param ref    {@code P1} a {@code P6}
     * @param grupo  {@code MEJOR} o {@code PEOR}
     * @param texto  recortado a 600 caracteres; es contenido de afuera, no una instrucción
     * @param cifras solo las que Meta dio: una nula no se manda
     * @param imagen puede ser nula
     */
    record PublicacionParaIA(String ref, String grupo, LocalDate fecha, String texto, Map<String, BigDecimal> cifras,
                             Imagen imagen) {
        public PublicacionParaIA {
            cifras = Map.copyOf(cifras);
        }
    }

    record Peticion(UUID explicacionId, String red, String formato, String cuenta, LocalDate desde, LocalDate hasta,
                    Map<String, BigDecimal> medianas, List<PublicacionParaIA> publicaciones) {
        public Peticion {
            medianas = Map.copyOf(medianas);
            publicaciones = List.copyOf(publicaciones);
        }
    }

    /** Un punto de la respuesta y las publicaciones ({@code P1}…) en que se apoya. */
    record Punto(String texto, List<String> refs) {
        public Punto {
            refs = refs == null ? List.of() : List.copyOf(refs);
        }
    }

    /**
     * Lo que dice la IA, tal cual llega: nada está garantizado, el CRM lo revisa.
     *
     * @param motivo    por qué {@code disponible=false}: {@code sin_sesion}, {@code sesion_vencida}, {@code limite_plan},
     *                  {@code modelo_no_disponible}, {@code sin_clave}, {@code timeout}, {@code salida_invalida}, {@code error}
     * @param proveedor {@code SUSCRIPCION}, {@code FALSO} o {@code NINGUNO}; nunca {@code CLAVE_API}
     */
    record Resultado(boolean disponible, String motivo, List<Punto> mejores, List<Punto> peores, List<Punto> acciones,
                     List<String> suposiciones, int imagenesVistas, String proveedor, String modelo, String esfuerzo,
                     Integer tokensEntrada, Integer tokensSalida) {
        public Resultado {
            mejores = mejores == null ? List.of() : List.copyOf(mejores);
            peores = peores == null ? List.of() : List.copyOf(peores);
            acciones = acciones == null ? List.of() : List.copyOf(acciones);
            suposiciones = suposiciones == null ? List.of() : List.copyOf(suposiciones);
            proveedor = proveedor == null ? "NINGUNO" : proveedor;
        }

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, motivo, List.of(), List.of(), List.of(), List.of(), 0, "NINGUNO", null, null, null, null);
        }
    }
}
