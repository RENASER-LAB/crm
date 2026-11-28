package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * El redactor del informe del coach en el {@code agent-service} (spec 043, FR-19 y FR-22): propone hasta 3 cambios exactos a partir de cifras que
 * calculó el CRM. Espejo de {@code POST /agent/coach/informe}. Lo implementa {@code agentclient} (HTTP, o un falso en {@code dev}). <b>Nunca
 * lanza</b>: si no hay sesión, plan o respuesta usable devuelve {@link Resultado#noDisponible(String)} con el motivo, y el CRM <b>nunca</b> cae a
 * la clave de pago (esa bandera vive en el agent-service y este puerto no la toca).
 */
public interface RedactorDelInforme {

    Resultado redactar(Peticion peticion);

    /** Un experimento A/B con lo que el modelo necesita para proponer adoptar su ganadora (el id es el objetivo del cambio). */
    record ExperimentoDelContexto(UUID id, String flujo, String paso, String varianteA, String varianteB, String veredicto) {
    }

    record Peticion(UUID informeId, UUID marcaId, String marcaNombre, LocalDate desde, LocalDate hasta, Map<String, BigDecimal> cifras,
                    List<String> objeciones, List<String> motivosDePase, String instrucciones, Integer instruccionesVersion,
                    List<ExperimentoDelContexto> experimentos, List<String> resultadosPrevios, int maxCambios,
                    List<DocumentosDelAgente.Doc> documentos) {
        public Peticion {
            cifras = Map.copyOf(cifras);
            objeciones = List.copyOf(objeciones);
            motivosDePase = List.copyOf(motivosDePase);
            experimentos = List.copyOf(experimentos);
            resultadosPrevios = List.copyOf(resultadosPrevios);
            documentos = List.copyOf(documentos);
        }
    }

    /** Un cambio tal como lo propone el modelo: nada está garantizado, el Validador del CRM lo revisa. */
    record CambioIA(String tipo, String objetivo, String titulo, String antes, String despues, String datoCifra, BigDecimal datoValor,
                    String resultadoEsperado) {
    }

    /**
     * @param proveedor {@code SUSCRIPCION}, {@code FALSO} o {@code NINGUNO}
     * @param motivo    por qué {@code disponible=false}: {@code sin_sesion}, {@code sesion_vencida}, {@code limite_plan}, {@code timeout},
     *                  {@code salida_invalida}, {@code error}
     */
    record Resultado(boolean disponible, String resumen, List<CambioIA> cambios, String proveedor, String modelo, Integer tokensEntrada,
                     Integer tokensSalida, BigDecimal costoUsd, String motivo) {
        public Resultado {
            resumen = resumen == null ? "" : resumen;
            cambios = cambios == null ? List.of() : List.copyOf(cambios);
            proveedor = proveedor == null ? "NINGUNO" : proveedor;
        }

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, "", List.of(), "NINGUNO", null, null, null, null, motivo);
        }
    }
}
