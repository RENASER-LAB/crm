package com.renaser.crm.renaser_crm.clientes.web;

import com.renaser.crm.renaser_crm.clientes.aplicacion.GestionClientes;
import com.renaser.crm.renaser_crm.clientes.dominio.OrigenDeCliente;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** La marca «Cliente» de una persona desde su ficha (spec 040, FR-35 y FR-47). El teléfono no viaja en la URL: va el id público del contacto. */
@RestController
@RequestMapping("/api/admin/contactos/{contactoId}/clientes")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class ClientesDePersonaController {

    private static final String ACTOR = "CONSOLA";

    private final GestionClientes clientes;
    private final ResolvedorDeContactos contactos;
    private final ConsultaDeMarcas marcas;

    public ClientesDePersonaController(GestionClientes clientes, ResolvedorDeContactos contactos, ConsultaDeMarcas marcas) {
        this.clientes = clientes;
        this.contactos = contactos;
        this.marcas = marcas;
    }

    public record ClienteRequest(UUID marcaId, String programa, LocalDate compradoEn, String nota) {
    }

    public record ClienteDePersona(UUID id, UUID marcaId, String marca, String programa, LocalDate compradoEn, String nota, String origen) {
    }

    private String telefono(UUID contactoId) {
        return contactos.telefonoDe(contactoId).orElseThrow(() -> new RecursoNoEncontradoException("No encontramos a esa persona"));
    }

    private ClienteDePersona vista(com.renaser.crm.renaser_crm.clientes.dominio.ClienteDeMarca c) {
        return new ClienteDePersona(c.id(), c.marcaId(), marcas.marca(c.marcaId()).map(ConsultaDeMarcas.Datos::nombre).orElse(""), c.programa(),
                c.compradoEn(), c.nota(), c.origen().name());
    }

    @GetMapping
    public List<ClienteDePersona> listar(@PathVariable UUID contactoId) {
        return clientes.dePersona(telefono(contactoId)).stream().map(this::vista).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClienteDePersona poner(@PathVariable UUID contactoId, @RequestBody ClienteRequest c) {
        String telefono = telefono(contactoId);
        if (c.marcaId() == null) throw new RecursoNoEncontradoException("Falta la marca.");
        return vista(clientes.poner(c.marcaId(), telefono, c.programa(), c.compradoEn(), c.nota(), OrigenDeCliente.MANUAL, null, ACTOR));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quitar(@PathVariable UUID contactoId, @PathVariable UUID id) {
        clientes.quitar(id, telefono(contactoId), ACTOR);
    }
}
