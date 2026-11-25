package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el agente del bot le pide al CRM para sus herramientas (spec 041, C-05): el perfil de la persona, lo que aprendió de ella, la etapa «Cita»
 * y los hechos de la entrada de un evento. Todo se resuelve contra la <b>marca de la cuenta</b> (el número por el que escribe la persona) y contra la
 * persona del {@code interlocutor}, nunca contra un dato que venga en un texto. Lo implementa {@code agente}; lo consume {@code conversationclient}.
 */
public interface AgenteParaElBot {

    /** Lo que {@code calificar} guardó (nulo si nada) y tres hechos de la persona en la marca. */
    record Perfil(String nombre, String negocio, String temperatura, String dolor, String notas, boolean asistio, boolean tieneCita,
                  boolean pagoValidado, boolean inscrita) {
    }

    /** Lo que el agente aprendió; los campos nulos no se tocan. */
    record Calificacion(String nombre, String negocio, String temperatura, String dolor, String notas) {
    }

    /**
     * @param cupos los que quedan; nulo si la campaña no tiene límite
     * @param yaOfrecida la persona ya tiene una reserva o una orden de esa entrada
     */
    record Entrada(boolean gratis, BigDecimal monto, Integer cupos, boolean yaOfrecida) {
    }

    /** Un rechazo de negocio con su estado y código estables. */
    class Rechazo extends RuntimeException {
        public final int estado;
        public final String codigo;

        public Rechazo(int estado, String codigo) {
            super(codigo);
            this.estado = estado;
            this.codigo = codigo;
        }
    }

    /** La marca a la que pertenece la cuenta; vacío si no tiene. */
    Optional<UUID> marcaDe(UUID cuentaId);

    /** @param eventoId el evento de la campaña, para {@code inscrita}; nulo = inscrita en cualquier evento de la marca */
    Perfil perfil(UUID cuentaId, String interlocutor, UUID eventoId);

    /** Guarda lo aprendido (upsert por marca y persona) y devuelve el perfil. 422 {@code calificacion_invalida} o {@code dato_delicado}. */
    Perfil calificar(UUID cuentaId, String interlocutor, Calificacion calificacion);

    /**
     * Marca la etapa «Cita» de la persona en el evento.
     *
     * @throws Rechazo 404 {@code evento_no_encontrado}; 409 {@code sin_cita} o {@code etapa_no_permitida}
     */
    void marcarCita(UUID cuentaId, String interlocutor, UUID eventoId);

    /** @throws Rechazo 404 {@code evento_no_encontrado} si el evento no es de la marca o no tiene campaña activa */
    Entrada entrada(UUID cuentaId, String interlocutor, UUID eventoId);
}
