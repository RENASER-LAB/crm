package com.renaser.crm.renaser_crm.citas.web;

import com.renaser.crm.renaser_crm.citas.aplicacion.ConsultaDeCitas;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Las citas de una persona para su ficha (spec 040, FR-33 y FR-47). El teléfono no viaja en la URL: va el id público del contacto. */
@RestController
@RequestMapping("/api/admin/contactos/{contactoId}/citas")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class CitasDePersonaController {

    public record CitaDePersona(UUID id, String agenda, String marca, Instant inicio, String zona, String estado, String origen) {
    }

    private final ConsultaDeCitas consulta;
    private final ResolvedorDeContactos contactos;

    public CitasDePersonaController(ConsultaDeCitas consulta, ResolvedorDeContactos contactos) {
        this.consulta = consulta;
        this.contactos = contactos;
    }

    @GetMapping
    public List<CitaDePersona> citas(@PathVariable UUID contactoId) {
        String telefono = contactos.telefonoDe(contactoId).orElseThrow(() -> new RecursoNoEncontradoException("No encontramos a esa persona"));
        return consulta.dePersona(telefono).stream().map(c -> new CitaDePersona(c.cita().id(), c.agenda(), c.marca(), c.cita().inicio(), c.zona(),
                c.cita().estado().name(), c.cita().origen().name())).toList();
    }
}
