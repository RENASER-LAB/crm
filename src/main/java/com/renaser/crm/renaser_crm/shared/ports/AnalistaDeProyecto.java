package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * El Analista de Proyecto del {@code agent-service} (spec 028): redacta el reporte de un alcance a partir de cifras que
 * Spring ya calculó. Espejo de {@code POST /agent/analisis-proyecto} en {@code contracts/openapi-agent.yaml}.
 *
 * <p>Lo implementa {@code agentclient/} (HTTP, o un falso en {@code dev}). <b>Nunca lanza</b>: si el agente no responde,
 * devuelve {@link Resultado#noDisponible(String)} con el motivo. Puede tardar minutos (esfuerzo alto): quien llama
 * lo hace desde un trabajo en segundo plano.
 */
public interface AnalistaDeProyecto {

    Resultado analizar(Peticion peticion);

    /** Una fila del desglose (por día, campaña o cuenta). */
    record Fila(String etiqueta, Map<String, BigDecimal> cifras) {
        public Fila {
            cifras = Map.copyOf(cifras);
        }
    }

    /**
     * @param alcanceTipo       {@code EVENTO}, {@code MARCA} o {@code CUENTA}
     * @param acceso            {@code PAGO}, {@code GRATIS} o {@code MIXTO}
     * @param maxPropuestas     cuántas propuestas para atraer más gente se piden (spec 032); 0 = solo el reporte
     * @param resultadosPrevios cómo les fue a las propuestas anteriores de la marca (spec 032, FR-010)
     */
    record Peticion(UUID tareaId, String alcanceTipo, UUID alcanceId, String alcanceNombre, LocalDate desde,
                    LocalDate hasta, String acceso, Map<String, BigDecimal> cifras, List<Fila> desglose,
                    String instruccionesTexto, String instruccionesVersion, int maxPropuestas,
                    List<ResultadoPrevio> resultadosPrevios) {
        public Peticion {
            cifras = Map.copyOf(cifras);
            desglose = List.copyOf(desglose);
            resultadosPrevios = resultadosPrevios == null ? List.of() : List.copyOf(resultadosPrevios);
        }

        /** Un reporte sin propuestas (la spec 028). */
        public Peticion(UUID tareaId, String alcanceTipo, UUID alcanceId, String alcanceNombre, LocalDate desde,
                        LocalDate hasta, String acceso, Map<String, BigDecimal> cifras, List<Fila> desglose,
                        String instruccionesTexto, String instruccionesVersion) {
            this(tareaId, alcanceTipo, alcanceId, alcanceNombre, desde, hasta, acceso, cifras, desglose,
                    instruccionesTexto, instruccionesVersion, 0, List.of());
        }
    }

    /** Una propuesta anterior y su veredicto ({@code FUNCIONO}, {@code NO_FUNCIONO}, {@code SIN_EVIDENCIA}). */
    record ResultadoPrevio(String tipo, String cambio, String veredicto) {
    }

    /**
     * Lo que propone la IA, tal cual llega: nada está garantizado, el Validador del CRM lo revisa.
     *
     * @param datoCifra nombre de la cifra del contexto que la respalda; puede faltar
     */
    record PropuestaIA(String tipo, String cambio, String datoCifra, BigDecimal datoValor, String cifraObjetivo,
                       String resultadoEsperado) {
    }

    /**
     * @param proveedor {@code SUSCRIPCION}, {@code CLAVE_API} o {@code NINGUNO}
     * @param motivo    por qué {@code disponible=false} (o por qué se usó el respaldo): {@code sin_sesion},
     *                  {@code sesion_vencida}, {@code limite_plan}, {@code sin_clave}, {@code timeout},
     *                  {@code salida_invalida}, {@code error}
     */
    record Resultado(boolean disponible, String texto, List<String> cifrasCitadas, String proveedor, String modelo,
                     String esfuerzo, Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd,
                     String motivo, List<PropuestaIA> propuestas) {

        public Resultado {
            texto = texto == null ? "" : texto;
            cifrasCitadas = cifrasCitadas == null ? List.of() : List.copyOf(cifrasCitadas);
            proveedor = proveedor == null ? "NINGUNO" : proveedor;
            propuestas = propuestas == null ? List.of() : List.copyOf(propuestas);
        }

        /** Sin propuestas (la spec 028). */
        public Resultado(boolean disponible, String texto, List<String> cifrasCitadas, String proveedor, String modelo,
                         String esfuerzo, Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd,
                         String motivo) {
            this(disponible, texto, cifrasCitadas, proveedor, modelo, esfuerzo, tokensEntrada, tokensSalida, costoUsd,
                    motivo, List.of());
        }

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, "", List.of(), "NINGUNO", null, null, null, null, null, motivo, List.of());
        }
    }
}
