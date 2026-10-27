package com.renaser.crm.renaser_crm.api.dto;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param telefono           E.164 completo. La consola es la herramienta del equipo en la puerta y
 *                           necesita poder llamar o escribir a quien no aparece; enmascarado no
 *                           sirve para eso. Sale sin autenticación delante, así que cualquiera con
 *                           la URL lo ve: ponerle una es deuda pendiente y anotada.
 * @param telefonoEnmascarado el mismo número tapado, para capturas y pantallas compartidas
 * @param pagoPendiente      se inscribió en algo de pago y todavía no pagó: está guardado como interesado,
 *                           pero sin entrada (specs/018, R0)
 */
public record AsistenteResumen(UUID id, String nombre, String telefono, String telefonoEnmascarado,
                               Estado estado, List<LocalDate> dias, Instant ultimoContacto,
                               boolean pagoPendiente) {
}
