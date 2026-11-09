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
     * @param alcanceTipo {@code EVENTO}, {@code PROYECTO} o {@code CUENTA}
     * @param acceso      {@code PAGO}, {@code GRATIS} o {@code MIXTO}
     */
    record Peticion(UUID tareaId, String alcanceTipo, UUID alcanceId, String alcanceNombre, LocalDate desde,
                    LocalDate hasta, String acceso, Map<String, BigDecimal> cifras, List<Fila> desglose,
                    String instruccionesTexto, String instruccionesVersion) {
        public Peticion {
            cifras = Map.copyOf(cifras);
            desglose = List.copyOf(desglose);
        }
    }

    /**
     * @param proveedor {@code SUSCRIPCION}, {@code CLAVE_API} o {@code NINGUNO}
     * @param motivo    por qué {@code disponible=false} (o por qué se usó el respaldo): {@code sin_sesion},
     *                  {@code sesion_vencida}, {@code limite_plan}, {@code sin_clave}, {@code timeout},
     *                  {@code salida_invalida}, {@code error}
     */
    record Resultado(boolean disponible, String texto, List<String> cifrasCitadas, String proveedor, String modelo,
                     String esfuerzo, Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd,
                     String motivo) {

        public Resultado {
            texto = texto == null ? "" : texto;
            cifrasCitadas = cifrasCitadas == null ? List.of() : List.copyOf(cifrasCitadas);
            proveedor = proveedor == null ? "NINGUNO" : proveedor;
        }

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, "", List.of(), "NINGUNO", null, null, null, null, null, motivo);
        }
    }
}
