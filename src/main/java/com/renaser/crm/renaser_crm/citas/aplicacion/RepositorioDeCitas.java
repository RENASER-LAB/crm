package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Bloqueo;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Tramo;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de la base (agendas, tramos, bloqueos, citas y avisos). Lo implementa {@code infraestructura.CitasJdbc}. */
public interface RepositorioDeCitas {

    // ------------------------------------------------------------------ agendas
    void insertarAgenda(Agenda agenda);

    void actualizarAgenda(Agenda agenda);

    Optional<Agenda> agenda(UUID id);

    List<Agenda> agendasDeMarca(UUID marcaId, boolean conArchivadas);

    List<Tramo> tramos(UUID agendaId);

    void reemplazarTramos(UUID agendaId, List<Tramo> tramos);

    List<Bloqueo> bloqueos(UUID agendaId);

    void insertarBloqueo(UUID agendaId, Bloqueo bloqueo);

    boolean quitarBloqueo(UUID agendaId, UUID bloqueoId);

    void guardarGoogle(UUID agendaId, String calendarioId, String refrescoCifrado, Instant ahora);

    Optional<String> refrescoCifrado(UUID agendaId);

    // ------------------------------------------------------------------ citas
    /** @throws org.springframework.dao.DuplicateKeyException si el horario ya está agendado o la clave de idempotencia se repite */
    void insertarCita(Cita cita);

    Optional<Cita> cita(UUID id);

    Optional<Cita> citaPorClave(String clave);

    /** Las citas {@code AGENDADA} de la agenda que terminan después de {@code desde}. */
    List<Cita> agendadasDesde(UUID agendaId, Instant desde);

    Optional<Cita> futuraAgendada(UUID agendaId, String telefono, Instant ahora);

    List<Cita> deAgenda(UUID agendaId, Instant desde, Instant hasta, EstadoDeCita estado);

    List<Cita> dePersona(String telefono);

    /** Cambia el estado; una cita que deja de estar {@code AGENDADA} suelta su horario. */
    void cambiarEstado(UUID citaId, EstadoDeCita estado, Instant ahora);

    void guardarGoogleEvento(UUID citaId, String eventoId);

    // ------------------------------------------------------------------ avisos
    /** @return {@code false} si la cita ya tenía un aviso de ese tipo (no se duplica) */
    boolean insertarAviso(AvisoDeCita aviso);

    List<AvisoDeCita> avisosDeCita(UUID citaId);

    Optional<AvisoDeCita> aviso(UUID id);

    List<AvisoDeCita> pendientesHasta(Instant ahora, int limite);

    /** Pasa a {@code CANCELADO} (con su motivo) los avisos {@code PENDIENTE} de la cita. */
    void cancelarPendientes(UUID citaId, String motivo);

    void marcarAviso(UUID avisoId, AvisoDeCita.Estado estado, String motivo, int intentos, Instant enviadoEn, Instant enviarEn);
}
