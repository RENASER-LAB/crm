package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Resuelve el id público de un contacto a su teléfono: primero por el índice de contactos de la ficha y, si la persona todavía no está ahí
 * (un cliente importado, una cita agendada desde el panel), por los teléfonos que ya guardan {@code cliente_marca} y {@code cita}.
 */
@Component
public class ResolvedorDeContactosImpl implements ResolvedorDeContactos {

    private final ContactosService contactos;
    private final JdbcClient jdbc;

    public ResolvedorDeContactosImpl(ContactosService contactos, JdbcClient jdbc) {
        this.contactos = contactos;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<String> telefonoDe(UUID contactoId) {
        try {
            return Optional.of(contactos.telefonoDe(contactoId));
        } catch (com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException e) {
            return jdbc.sql("select telefono_normalizado from crm.cliente_marca union select telefono_normalizado from crm.cita")
                    .query(String.class).list().stream().filter(t -> IndiceContactos.idDe(t).equals(contactoId)).findFirst();
        }
    }

    @Override
    public UUID idDe(String telefono) {
        return IndiceContactos.idDe(telefono);
    }
}
