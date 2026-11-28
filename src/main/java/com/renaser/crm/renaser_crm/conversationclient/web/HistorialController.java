package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.HistorialDePersona;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** El historial único de la persona en una marca para su ficha (spec 040, FR-45). El teléfono no viaja en la URL: va el id público del contacto. */
@RestController
@RequestMapping("/api/admin/contactos/{contactoId}/historial")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class HistorialController {

    private final HistorialDePersona historial;
    private final ResolvedorDeContactos contactos;

    public HistorialController(HistorialDePersona historial, ResolvedorDeContactos contactos) {
        this.historial = historial;
        this.contactos = contactos;
    }

    @GetMapping
    public HistorialDePersona.Pagina ver(@PathVariable UUID contactoId, @RequestParam UUID marca, @RequestParam(required = false) String cursor) {
        String telefono = contactos.telefonoDe(contactoId).orElseThrow(() -> new RecursoNoEncontradoException("No encontramos a esa persona"));
        return historial.de(telefono, marca, cursor);
    }
}
