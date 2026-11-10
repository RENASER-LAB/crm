package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * El Analista de Seguimiento del {@code agent-service} (spec 031): lee la conversación de un interesado con el bot y
 * devuelve etiquetas de un conjunto cerrado con la frase que las respalda, un ajuste de hasta ±10 puntos y un borrador.
 * Espejo de {@code POST /agent/seguimiento} en {@code contracts/openapi-agent.yaml}.
 *
 * <p>Lo implementa {@code agentclient/} (HTTP, o un falso en {@code dev}). <b>Nunca lanza</b>: si el agente no responde,
 * devuelve {@link Resultado#noDisponible(String)} con el motivo y el interesado queda calificado solo con el puntaje base.
 * Nada de lo que devuelve está garantizado: el Validador del CRM lo revisa.
 */
public interface AnalistaDeSeguimiento {

    Resultado leer(Peticion peticion);

    /** @param direccion {@code ENTRANTE} (la persona) o {@code SALIENTE} (el bot o el equipo) */
    record Mensaje(String direccion, String texto) {
    }

    /** Otro evento de la misma marca que se le puede ofrecer: nunca uno que ya se le ofreció. */
    record EventoAlterno(UUID id, String nombre, String dia, String precio) {
    }

    /**
     * @param nombre         solo el primer nombre
     * @param acceso         {@code PAGO} o {@code GRATIS}
     * @param etapa          {@code DATOS} o {@code DIA}
     * @param respuestaBot   {@code SI}, {@code NO} o {@code NINGUNA}
     * @param conversacion   del más viejo al más nuevo; ya sin teléfonos ni correos
     * @param comentario     lo que escribió una persona del equipo al pedir recalcular; puede faltar
     */
    record Peticion(UUID casoId, UUID marcaId, String marcaNombre, UUID eventoId, String eventoNombre, String acceso,
                    String precio, String dia, String nombre, String etapa, String respuestaBot, int puntajeBase,
                    boolean pagoPendiente, boolean asistioAntes, Integer cuposQueQuedan, List<Mensaje> conversacion,
                    boolean ventanaAbierta, List<EventoAlterno> otrosEventos, String comentario,
                    String instruccionesTexto, String instruccionesVersion) {
        public Peticion {
            conversacion = conversacion == null ? List.of() : List.copyOf(conversacion);
            otrosEventos = otrosEventos == null ? List.of() : List.copyOf(otrosEventos);
        }
    }

    record EtiquetaIA(String etiqueta, String frase) {
    }

    record AjusteIA(int puntos, String motivo, String frase) {
    }

    /**
     * @param motivo por qué {@code disponible=false}: {@code sin_sesion}, {@code sesion_vencida}, {@code limite_plan},
     *               {@code sin_clave}, {@code timeout}, {@code salida_invalida} o {@code error}
     */
    record Resultado(boolean disponible, List<EtiquetaIA> etiquetas, AjusteIA ajuste, String accion, String borrador,
                     UUID eventoOfrecidoId, String proveedor, String modelo, String esfuerzo, Integer tokensEntrada,
                     Integer tokensSalida, BigDecimal costoUsd, String motivo) {

        public Resultado {
            etiquetas = etiquetas == null ? List.of() : List.copyOf(etiquetas);
            proveedor = proveedor == null ? "NINGUNO" : proveedor;
        }

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, List.of(), null, null, null, null, "NINGUNO", null, null, null, null, null, motivo);
        }
    }
}
