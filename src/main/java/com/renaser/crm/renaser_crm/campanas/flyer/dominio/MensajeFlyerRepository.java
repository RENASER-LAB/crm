package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MensajeFlyerRepository extends JpaRepository<MensajeFlyer, UUID> {

    /** Todos los mensajes de la campaña por fecha. Para leer la conversación, {@link #conversacion}. */
    List<MensajeFlyer> findByCampanaIdOrderByCreadoEnAscIdAsc(UUID campanaId);

    /** El mensaje de la persona con esa petición, si ya se envió (FR-033). */
    Optional<MensajeFlyer> findByCampanaIdAndIdPeticion(UUID campanaId, UUID idPeticion);

    /** La respuesta del agente a un mensaje de la persona. */
    Optional<MensajeFlyer> findByEnRespuestaA(UUID mensajeId);

    /**
     * La conversación de una campaña: cada mensaje de la persona, del más antiguo al más nuevo,
     * seguido de la respuesta del agente. La pareja se guarda en la misma transacción y con la misma
     * hora (R17), así que su orden sale de {@code en_respuesta_a}, no de la fecha.
     */
    default List<MensajeFlyer> conversacion(UUID campanaId) {
        List<MensajeFlyer> todos = findByCampanaIdOrderByCreadoEnAscIdAsc(campanaId);
        Map<UUID, MensajeFlyer> respuestas = todos.stream()
                .filter(m -> m.getEnRespuestaA() != null)
                .collect(Collectors.toMap(MensajeFlyer::getEnRespuestaA, Function.identity()));
        List<MensajeFlyer> orden = new ArrayList<>(todos.size());
        for (MensajeFlyer m : todos) {
            if (m.getAutor() == MensajeFlyer.Autor.PERSONA) {
                orden.add(m);
                MensajeFlyer respuesta = respuestas.get(m.getId());
                if (respuesta != null) {
                    orden.add(respuesta);
                }
            }
        }
        return orden;
    }
}
