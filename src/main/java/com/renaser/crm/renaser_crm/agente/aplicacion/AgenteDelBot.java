package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.agente.aplicacion.RepositorioDeCalificaciones.Fila;
import com.renaser.crm.renaser_crm.agente.dominio.DatosDelicados;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AgenteParaElBot;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import com.renaser.crm.renaser_crm.shared.ports.EtapaDeOportunidad;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las rutas que el agente del bot usa para sus herramientas (spec 041, C-05). La persona es siempre la del {@code interlocutor} de la cuenta y la
 * marca, la de esa cuenta: nada de lo que diga un texto cambia a quién se le guarda o se le marca algo. La calificación se suma a lo que el CRM
 * ya sabe de la persona (asistencia, cita y pago salen de sus tablas) y no calcula ningún puntaje aparte.
 */
@Service
public class AgenteDelBot implements AgenteParaElBot {

    private static final Set<String> TEMPERATURAS = Set.of("FRIO", "TIBIO", "CALIENTE");
    private static final String AUTOR = "agente";

    private final ConsultaDeMarcas marcas;
    private final RepositorioDeCalificaciones calificaciones;
    private final HechosDeLaPersona hechos;
    private final EtapaDeOportunidad etapas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AgenteDelBot(ConsultaDeMarcas marcas, RepositorioDeCalificaciones calificaciones, HechosDeLaPersona hechos,
                        EtapaDeOportunidad etapas, AuditoriaService auditoria, Clock reloj) {
        this.marcas = marcas;
        this.calificaciones = calificaciones;
        this.hechos = hechos;
        this.etapas = etapas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Override
    public Optional<UUID> marcaDe(UUID cuentaId) {
        return marcas.marcaDeCuenta(cuentaId);
    }

    private UUID marca(UUID cuentaId) {
        return marcas.marcaDeCuenta(cuentaId).orElseThrow(() -> new Rechazo(404, "marca_no_encontrada"));
    }

    private static String telefono(String interlocutor) {
        return "+" + interlocutor;
    }

    @Override
    @Transactional(readOnly = true)
    public Perfil perfil(UUID cuentaId, String interlocutor, UUID eventoId) {
        UUID marca = marca(cuentaId);
        if (eventoId != null && !hechos.eventoEsDeLaMarca(eventoId, marca)) throw new Rechazo(404, "evento_no_encontrado");
        return armar(marca, telefono(interlocutor), eventoId);
    }

    private Perfil armar(UUID marca, String telefono, UUID eventoId) {
        Fila f = calificaciones.de(marca, telefono).orElse(null);
        return new Perfil(f == null ? null : f.nombre(), f == null ? null : f.negocio(), f == null ? null : f.temperatura(),
                f == null ? null : f.dolor(), f == null ? null : f.notas(), hechos.asistio(marca, telefono),
                hechos.tieneCita(marca, telefono, reloj.instant()), hechos.pagoValidado(marca, telefono), hechos.inscrita(marca, telefono, eventoId));
    }

    @Override
    @Transactional
    public Perfil calificar(UUID cuentaId, String interlocutor, Calificacion c) {
        UUID marca = marca(cuentaId);
        String telefono = telefono(interlocutor);
        String nombre = limpio(c.nombre(), 60), negocio = limpio(c.negocio(), 120), dolor = limpio(c.dolor(), 200), notas = limpio(c.notas(), 500);
        String temperatura = c.temperatura() == null ? null : c.temperatura().strip().toUpperCase(java.util.Locale.ROOT);
        if (temperatura != null && !TEMPERATURAS.contains(temperatura)) throw new Rechazo(422, "calificacion_invalida");
        if (nombre == null && negocio == null && dolor == null && notas == null && temperatura == null) throw new Rechazo(422, "calificacion_invalida");
        for (String t : new String[] {nombre, negocio, dolor, notas}) {
            if (DatosDelicados.contiene(t)) throw new Rechazo(422, "dato_delicado");
        }
        Fila actual = calificaciones.de(marca, telefono).orElse(new Fila(null, null, null, null, null, "AGENTE"));
        calificaciones.guardar(marca, telefono, new Fila(nombre != null ? nombre : actual.nombre(), negocio != null ? negocio : actual.negocio(),
                temperatura != null ? temperatura : actual.temperatura(), dolor != null ? dolor : actual.dolor(),
                notas != null ? notas : actual.notas(), "AGENTE"), reloj.instant());
        return armar(marca, telefono, null);
    }

    /** Vacío = no viene; con texto, sin espacios de más; un largo mayor al de la tabla es 422. */
    private static String limpio(String texto, int maximo) {
        if (texto == null || texto.isBlank()) return null;
        String t = texto.strip();
        if (t.codePointCount(0, t.length()) > maximo) throw new Rechazo(422, "calificacion_invalida");
        return t;
    }

    @Override
    @Transactional
    public void marcarCita(UUID cuentaId, String interlocutor, UUID eventoId) {
        UUID marca = marca(cuentaId);
        String telefono = telefono(interlocutor);
        if (!hechos.eventoEsDeLaMarca(eventoId, marca)) throw new Rechazo(404, "evento_no_encontrado");
        var cita = hechos.citaAgendadaEn(marca, eventoId, telefono).orElseThrow(() -> new Rechazo(409, "sin_cita"));
        // Un PERDIDO que el equipo puso después de agendar la cita, o un CLIENTE, no se pisan: eso lo decide una persona.
        if (!etapas.marcarCita(telefono, eventoId, AUTOR, cita)) throw new Rechazo(409, "etapa_no_permitida");
    }

    @Override
    @Transactional(readOnly = true)
    public Entrada entrada(UUID cuentaId, String interlocutor, UUID eventoId) {
        UUID marca = marca(cuentaId);
        if (!hechos.eventoEsDeLaMarca(eventoId, marca)) throw new Rechazo(404, "evento_no_encontrado");
        var e = hechos.entrada(eventoId, telefono(interlocutor)).orElseThrow(() -> new Rechazo(404, "evento_no_encontrado"));
        return new Entrada(e.gratis(), e.monto(), e.cupos(), e.yaOfrecida());
    }
}
