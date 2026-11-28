package com.renaser.crm.renaser_crm.citas.infraestructura;

import com.renaser.crm.renaser_crm.citas.aplicacion.CalendarioDeResponsable;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Google de mentira para pruebas y demo ({@code renaser.google.modo=fake}): guarda los eventos en memoria y deja programar lo ocupado. */
public class CalendarioFalso implements CalendarioDeResponsable {

    public final Map<String, Evento> eventos = new ConcurrentHashMap<>();
    public final List<Intervalo> ocupados = new CopyOnWriteArrayList<>();
    public final List<String> llamadas = new CopyOnWriteArrayList<>();
    public volatile boolean caido;

    @Override
    public boolean configurado() {
        return true;
    }

    @Override
    public String urlDeConexion(String estado) {
        return "https://accounts.example.test/auth?state=" + estado;
    }

    @Override
    public Conexion completar(String codigo) {
        if (codigo == null || codigo.isBlank()) throw new NoDisponible("Falta el código de Google.");
        return new Conexion("refresco-falso-" + codigo, "responsable@example.test");
    }

    private void vivo() {
        if (caido) throw new NoDisponible("Google no respondió.");
    }

    @Override
    public List<Intervalo> ocupados(String refresco, String calendarioId, Instant desde, Instant hasta) {
        vivo();
        llamadas.add("ocupados");
        List<Intervalo> lista = new ArrayList<>(ocupados);
        eventos.values().forEach(e -> lista.add(new Intervalo(e.inicio(), e.fin())));
        return lista;
    }

    @Override
    public String crearEvento(String refresco, String calendarioId, Evento evento) {
        vivo();
        String id = "ev-" + UUID.randomUUID();
        eventos.put(id, evento);
        llamadas.add("crear");
        return id;
    }

    @Override
    public void moverEvento(String refresco, String calendarioId, String eventoId, Evento evento) {
        vivo();
        eventos.put(eventoId, evento);
        llamadas.add("mover");
    }

    @Override
    public void borrarEvento(String refresco, String calendarioId, String eventoId) {
        vivo();
        eventos.remove(eventoId);
        llamadas.add("borrar");
    }
}
