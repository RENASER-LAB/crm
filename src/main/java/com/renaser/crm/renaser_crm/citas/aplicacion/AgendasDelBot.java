package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.AgendasParaElBot;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las agendas vistas por el bot (spec 040, FR-24 y FR-25). La identidad es la del bot ({@code account_id} e interlocutor); la agenda y la cita
 * deben ser de la <b>marca del número</b>, si no es 404. Quien agenda desde aquí deja el origen {@code BOT}.
 */
@Service
public class AgendasDelBot implements AgendasParaElBot {

    private final RepositorioDeCitas repositorio;
    private final DisponibilidadDeAgenda disponibilidad;
    private final AgendarCita agendar;
    private final ReagendarCita reagendar;
    private final ConsultaDeMarcas marcas;
    private final ConstructorDeAvisos constructor;

    public AgendasDelBot(RepositorioDeCitas repositorio, DisponibilidadDeAgenda disponibilidad, AgendarCita agendar, ReagendarCita reagendar,
                         ConsultaDeMarcas marcas, ConstructorDeAvisos constructor) {
        this.repositorio = repositorio;
        this.disponibilidad = disponibilidad;
        this.agendar = agendar;
        this.reagendar = reagendar;
        this.marcas = marcas;
        this.constructor = constructor;
    }

    private Optional<Agenda> deLaMarca(UUID agendaId, UUID cuentaId) {
        Optional<UUID> marca = marcas.marcaDeCuenta(cuentaId);
        return repositorio.agenda(agendaId).filter(a -> a.activa() && !a.archivada() && marca.filter(a.marcaId()::equals).isPresent());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Horarios> horarios(UUID agendaId, UUID cuentaId, int limite, Instant despues) {
        return deLaMarca(agendaId, cuentaId).map(a -> armar(a, limite, despues));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Horarios> horariosDeCita(UUID citaId, UUID cuentaId, int limite, Instant despues) {
        return repositorio.cita(citaId).flatMap(c -> deLaMarca(c.agendaId(), cuentaId)).map(a -> armar(a, limite, despues));
    }

    private Horarios armar(Agenda a, int limite, Instant despues) {
        int tope = Math.max(1, Math.min(limite, 50));
        var lista = disponibilidad.siguientes(a, despues == null ? null : despues.getEpochSecond(), tope + 1);
        var items = lista.stream().limit(tope).map(h -> new Horario(h.inicio(), h.fin(), local(a, h.inicio()))).toList();
        Instant siguiente = lista.size() > tope ? items.getLast().inicio() : null;
        return new Horarios(a.id(), a.nombre(), a.zona(), items, siguiente);
    }

    private static String local(Agenda a, Instant i) {
        return i.atZone(a.zonaId()).toOffsetDateTime().toString();
    }

    @Override
    @Transactional
    public CitaAgendada agendar(UUID agendaId, UUID cuentaId, String interlocutor, String nombre, Instant inicio, String clave) {
        Agenda a = deLaMarca(agendaId, cuentaId).orElseThrow(() -> new Rechazo(404, "agenda_no_encontrada", null));
        try {
            return aRespuesta(a, agendar.agendar(new AgendarCita.Pedido(a.id(), "+" + interlocutor, nombre, inicio, clave, OrigenDeCita.BOT, "bot")));
        } catch (RechazoConCodigoException e) {
            throw traducir(e, a);
        }
    }

    @Override
    @Transactional
    public CitaAgendada reagendar(UUID citaId, UUID cuentaId, String interlocutor, Instant inicio, String clave) {
        Cita c = repositorio.cita(citaId).filter(x -> x.telefono().equals("+" + interlocutor)).orElseThrow(() -> new Rechazo(404, "cita_no_encontrada", null));
        Agenda a = repositorio.agenda(c.agendaId()).filter(x -> marcas.marcaDeCuenta(cuentaId).filter(x.marcaId()::equals).isPresent())
                .orElseThrow(() -> new Rechazo(404, "cita_no_encontrada", null));
        try {
            return aRespuesta(a, reagendar.reagendar(c.id(), inicio, clave, OrigenDeCita.BOT, "bot"));
        } catch (RechazoConCodigoException e) {
            throw traducir(e, a);
        }
    }

    private CitaAgendada aRespuesta(Agenda a, Cita c) {
        return new CitaAgendada(c.id(), a.id(), c.inicio(), c.fin(), local(a, c.inicio()), constructor.horaLocal(a, c.inicio()), a.responsable(),
                a.enlaceVideollamada(), constructor.textoDeConfirmacion(a, c), c.estado().name());
    }

    private Rechazo traducir(RechazoConCodigoException e, Agenda a) {
        CitaRef existente = null;
        if ("ya_tiene_cita".equals(e.getCodigo())) {
            var m = java.util.regex.Pattern.compile("\\(([0-9a-f-]{36})\\)").matcher(e.getMessage());
            if (m.find()) {
                existente = repositorio.cita(UUID.fromString(m.group(1))).map(c -> new CitaRef(c.id(), c.inicio(), local(a, c.inicio()))).orElse(null);
            }
        }
        return new Rechazo(e.getEstado(), e.getCodigo(), existente);
    }
}
