package com.renaser.crm.renaser_crm.devsupport;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.renaser.crm.renaser_crm.shared.events.EstadoAsistente;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;

/**
 * STAND-IN DE P2 para el puerto propuesto {@code MessagingContextSource}.
 *
 * <p>Registro en memoria que alimenta el harness de demo y los tests. Deliberadamente tonto:
 * guarda lo que le den y lo devuelve. <b>No lee ni escribe ninguna tabla de P2</b>, que es
 * justamente el punto — cuando P2 implemente el puerto de verdad contra su dominio, esto se
 * borra y nada más cambia.
 *
 * <p>Permite además mover el estado de la inscripción desde un test, que es como se comprueban
 * las reglas de supresión sin tener la máquina de estados de P2.
 */
public class RegistroMessagingContext implements MessagingContextSource {

    private final Map<UUID, MessagingContext> porAsistente = new ConcurrentHashMap<>();
    private final Map<String, UUID> porTelefono = new ConcurrentHashMap<>();

    public void registrar(MessagingContext contexto) {
        porAsistente.put(contexto.asistenteId(), contexto);
        porTelefono.put(contexto.telefonoE164(), contexto.asistenteId());
    }

    /** Simula la transición que en producción decide P2. Sólo para demo y pruebas. */
    public void cambiarEstado(UUID asistenteId, EstadoAsistente nuevo) {
        MessagingContext actual = porAsistente.get(asistenteId);
        if (actual == null) {
            return;
        }
        List<UUID> dias = actual.inscripcion() == null ? List.of() : actual.inscripcion().dias();
        registrar(new MessagingContext(actual.asistenteId(), actual.nombre(), actual.telefonoE164(),
                actual.evento(), actual.dias(), new MessagingContext.Inscripcion(nuevo, dias)));
    }

    public void limpiar() {
        porAsistente.clear();
        porTelefono.clear();
    }

    @Override
    public Optional<MessagingContext> loadForMessaging(UUID asistenteId) {
        return Optional.ofNullable(porAsistente.get(asistenteId));
    }

    @Override
    public Optional<MessagingContext> porTelefono(String telefonoE164) {
        return Optional.ofNullable(porTelefono.get(telefonoE164)).map(porAsistente::get);
    }
}
