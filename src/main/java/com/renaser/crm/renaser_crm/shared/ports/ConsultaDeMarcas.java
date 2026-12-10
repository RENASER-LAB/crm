package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que los módulos de material, citas y clientes (spec 040) necesitan saber de una marca: si existe, si está archivada, cuáles son
 * sus números del bot y su mensaje para clientes. Lo implementa {@code marcas}; así ninguno de los tres importa sus tripas.
 */
public interface ConsultaDeMarcas {

    record Datos(UUID id, String nombre, boolean archivada) {
    }

    Optional<Datos> marca(UUID marcaId);

    /** Los números del bot ({@code cuenta_marca}) de la marca. */
    List<UUID> cuentasDe(UUID marcaId);

    /** La marca a la que pertenece un número del bot, si tiene. */
    Optional<UUID> marcaDeCuenta(UUID cuentaId);

    Optional<String> mensajeCliente(UUID marcaId);

    void guardarMensajeCliente(UUID marcaId, String mensaje, Instant ahora);
}
