package com.renaser.crm.renaser_crm.clientes.aplicacion;

import com.renaser.crm.renaser_crm.clientes.dominio.ClienteDeMarca;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de la base. Lo implementa {@code infraestructura.ClientesJdbc}. */
public interface RepositorioDeClientes {

    /** Una acción pendiente de empujar al bot ({@code cliente_sync}). */
    record Pendiente(UUID id, UUID marcaId, String telefono, String programa, String accion, LocalDate compradoEn, int intentos) {
    }

    Optional<ClienteDeMarca> cliente(UUID marcaId, String telefono, String programa);

    Optional<ClienteDeMarca> cliente(UUID id);

    void insertar(ClienteDeMarca cliente);

    void actualizar(ClienteDeMarca cliente);

    void borrar(UUID id);

    List<ClienteDeMarca> deLaMarca(UUID marcaId, String q, int desde, int cantidad);

    long contarDeLaMarca(UUID marcaId, String q);

    List<ClienteDeMarca> dePersona(String telefono);

    /** Todos los clientes de la marca (para reconciliar un número). */
    List<ClienteDeMarca> todosDeLaMarca(UUID marcaId);

    void encolar(UUID marcaId, String telefono, String programa, String accion, LocalDate compradoEn, Instant ahora);

    List<Pendiente> pendientes(int limite);

    void marcarEnviadas(List<UUID> ids, Instant ahora);

    void sumarIntento(List<UUID> ids);
}
