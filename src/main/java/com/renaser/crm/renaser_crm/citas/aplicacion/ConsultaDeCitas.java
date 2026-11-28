package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lectura de citas para el panel (spec 040, FR-33): por agenda y rango, con sus avisos, y las de una persona para su ficha. */
@Service
public class ConsultaDeCitas {

    public record CitaConAvisos(Cita cita, List<AvisoDeCita> avisos, boolean marcaEtapa) {
    }

    public record DePersona(Cita cita, String agenda, String marca, String zona) {
    }

    private final RepositorioDeCitas repositorio;
    private final ConsultaDeMarcas marcas;

    public ConsultaDeCitas(RepositorioDeCitas repositorio, ConsultaDeMarcas marcas) {
        this.repositorio = repositorio;
        this.marcas = marcas;
    }

    @Transactional(readOnly = true)
    public List<CitaConAvisos> deAgenda(UUID agendaId, Instant desde, Instant hasta, EstadoDeCita estado) {
        Agenda a = repositorio.agenda(agendaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa agenda."));
        return repositorio.deAgenda(agendaId, desde, hasta, estado).stream().map(c -> con(a, c)).toList();
    }

    @Transactional(readOnly = true)
    public CitaConAvisos detalle(UUID citaId) {
        Cita c = repositorio.cita(citaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa cita."));
        return con(repositorio.agenda(c.agendaId()).orElseThrow(), c);
    }

    private CitaConAvisos con(Agenda a, Cita c) {
        return new CitaConAvisos(c, repositorio.avisosDeCita(c.id()), AgendarCita.marcaEtapa(a));
    }

    @Transactional(readOnly = true)
    public List<DePersona> dePersona(String telefono) {
        return repositorio.dePersona(telefono).stream().map(c -> {
            Agenda a = repositorio.agenda(c.agendaId()).orElseThrow();
            return new DePersona(c, a.nombre(), marcas.marca(a.marcaId()).map(ConsultaDeMarcas.Datos::nombre).orElse(""), a.zona());
        }).toList();
    }
}
