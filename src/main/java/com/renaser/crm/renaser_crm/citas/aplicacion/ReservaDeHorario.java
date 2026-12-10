package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import com.renaser.crm.renaser_crm.citas.dominio.PlanDeAvisos;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Clock;
import java.time.Instant;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/** Las reglas que comparten agendar y reagendar: que el horario exista y esté libre, guardar la cita sin choques y programar sus avisos. */
@Component
class ReservaDeHorario {

    private final RepositorioDeCitas repositorio;
    private final DisponibilidadDeAgenda disponibilidad;
    private final Clock reloj;

    ReservaDeHorario(RepositorioDeCitas repositorio, DisponibilidadDeAgenda disponibilidad, Clock reloj) {
        this.repositorio = repositorio;
        this.disponibilidad = disponibilidad;
        this.reloj = reloj;
    }

    /** 422 {@code horario_invalido} si no está en la grilla (o ya pasó); 409 {@code horario_ocupado} si está pero no libre. */
    void exigirLibre(Agenda a, Instant inicio) {
        Instant ahora = reloj.instant();
        if (inicio == null || !GrillaDeHorarios.enLaGrilla(a.zonaId(), a.duracionMin(), a.anticipacionHoras(), a.diasAdelante(),
                repositorio.tramos(a.id()), repositorio.bloqueos(a.id()).stream().map(b -> new Intervalo(b.desde(), b.hasta())).toList(),
                inicio, ahora)) {
            throw new RechazoConCodigoException(422, "horario_invalido", "Ese horario no existe en la agenda o ya pasó.");
        }
        if (!disponibilidad.libres(a).contains(inicio)) throw ocupado();
    }

    /** Guarda la cita; si dos pedidos llegan a la vez por el mismo horario, la restricción única deja pasar a uno y el otro recibe 409. */
    void guardar(Cita cita) {
        try {
            repositorio.insertarCita(cita);
        } catch (DuplicateKeyException e) {
            throw ocupado();
        }
    }

    void programarAvisos(Agenda a, Cita cita) {
        Instant ahora = reloj.instant();
        for (PlanDeAvisos.Previsto p : PlanDeAvisos.de(a, cita.inicio(), ahora)) {
            repositorio.insertarAviso(new AvisoDeCita(Uuid7.nuevo(), cita.id(), p.tipo(), p.enviarEn(), p.estado(), p.motivo(), 0, null));
        }
    }

    static RechazoConCodigoException ocupado() {
        return new RechazoConCodigoException(409, "horario_ocupado", "Ese horario ya no está libre: elige otro.");
    }
}
