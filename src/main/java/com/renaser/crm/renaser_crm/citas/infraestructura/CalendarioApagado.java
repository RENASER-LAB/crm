package com.renaser.crm.renaser_crm.citas.infraestructura;

import com.renaser.crm.renaser_crm.citas.aplicacion.CalendarioDeResponsable;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import java.time.Instant;
import java.util.List;

/** Sin credenciales de Google en el servidor: nada se conecta y las agendas funcionan solo con su propia grilla. */
public class CalendarioApagado implements CalendarioDeResponsable {

    @Override
    public boolean configurado() {
        return false;
    }

    @Override
    public String urlDeConexion(String estado) {
        throw new NoDisponible("Google Calendar no está configurado en el servidor.");
    }

    @Override
    public Conexion completar(String codigo) {
        throw new NoDisponible("Google Calendar no está configurado en el servidor.");
    }

    @Override
    public List<Intervalo> ocupados(String refresco, String calendarioId, Instant desde, Instant hasta) {
        return List.of();
    }

    @Override
    public String crearEvento(String refresco, String calendarioId, Evento evento) {
        throw new NoDisponible("Google Calendar no está configurado en el servidor.");
    }

    @Override
    public void moverEvento(String refresco, String calendarioId, String eventoId, Evento evento) {
        throw new NoDisponible("Google Calendar no está configurado en el servidor.");
    }

    @Override
    public void borrarEvento(String refresco, String calendarioId, String eventoId) {
        throw new NoDisponible("Google Calendar no está configurado en el servidor.");
    }
}
