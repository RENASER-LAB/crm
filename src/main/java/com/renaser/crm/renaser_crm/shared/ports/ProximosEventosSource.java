package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Los eventos que todavía se pueden ofrecer a quien escribe: «📅 Próximos eventos» del menú del bot.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}), solo lectura. Consume <b>P1</b> ({@code agentclient}),
 * que no puede leer las tablas de eventos por su cuenta.
 */
public interface ProximosEventosSource {

    /**
     * Publicados y con algún día que aún no terminó, el más cercano primero.
     *
     * @param maximo cuántos como mucho (una lista de WhatsApp admite 10 filas)
     */
    List<EventoProximo> proximos(int maximo);

    /**
     * Un evento concreto, publicado o no: el de la persona puede estar oculto de la lista y aun
     * así hay que poder decirle dónde es. {@code dias} trae solo los que no terminaron; vacío
     * significa que el evento ya pasó.
     */
    Optional<EventoProximo> de(UUID eventoId);

    /**
     * @param dias            los que aún no terminaron, en orden; el primero es «cuándo es»
     * @param ultimoDia       el último día del evento, haya pasado o no (para decir «fue el…»)
     * @param respuestaIa     si nada coincide, intentar una respuesta con IA antes de pasar al
     *                        equipo (interruptor por evento, V13; apagado por defecto)
     */
    record EventoProximo(UUID id, String slug, String nombre, String sede, boolean inscripcionWhatsapp,
                         List<Dia> dias, LocalDate ultimoDia, boolean respuestaIa) {

        public EventoProximo {
            dias = dias == null ? List.of() : List.copyOf(dias);
        }

        /** Sin respuesta con IA (la forma de antes de V13). */
        public EventoProximo(UUID id, String slug, String nombre, String sede, boolean inscripcionWhatsapp,
                             List<Dia> dias, LocalDate ultimoDia) {
            this(id, slug, nombre, sede, inscripcionWhatsapp, dias, ultimoDia, false);
        }

        public Optional<Dia> primerDia() {
            return dias.stream().findFirst();
        }

        public boolean yaPaso() {
            return dias.isEmpty();
        }
    }

    record Dia(LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }
}
