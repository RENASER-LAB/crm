package com.renaser.crm.renaser_crm.invitaciones.aplicacion;

import com.renaser.crm.renaser_crm.invitaciones.dominio.Publico.Persona;
import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ContactosDelBot;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Lo que muestra la pestaña «Invitar»: cuántas personas pueden recibir la invitación, por qué número, el mensaje y el resultado. */
@Service
public class ConsultarInvitaciones {

    /** Cuántas salieron, cuántas ya conversaban, cuántas quedaron fuera, cuántas dijeron que sí y cuántas esperan. */
    public record Resumen(int enviadas, int yaConversaban, int fuera, int dijeronSi, int pendientes) {
    }

    /** @param numero el número visible por el que sale; nulo si el evento usa el principal */
    public record Panel(boolean puedeInvitar, String razon, String numero, int publico, String previa, Resumen resumen) {
    }

    private final PublicoDeInvitacion publico;
    private final InvitacionesJdbc jdbc;
    private final Clock reloj;

    public ConsultarInvitaciones(PublicoDeInvitacion publico, InvitacionesJdbc jdbc, Clock reloj) {
        this.publico = publico;
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    static final String ENVIANDO = "Se está enviando la invitación";

    public Panel panel(UUID eventoId) {
        Instant ahora = reloj.instant();
        var evento = jdbc.evento(eventoId).orElseThrow(() -> new RecursoNoEncontradoException("Evento no encontrado"));
        var conteo = jdbc.conteo(eventoId);
        var resumen = new Resumen(conteo.enviadas(), conteo.yaConversaban(), conteo.fuera(), conteo.dijeronSi(),
                conteo.pendientes());
        String numero = jdbc.numeros(eventoId).stream().findFirst().map(InvitacionesJdbc.NumeroDatos::numeroVisible).orElse(null);
        String dia = jdbc.proximoDia(evento, ahora).map(TextoDeInvitacion::dia).orElse(null);

        List<Persona> personas = List.of();
        String razon = null;
        if (jdbc.campanaActiva(eventoId).isEmpty()) {
            razon = InvitarAlEvento.SIN_CAMPANA;
        } else if (dia == null) {
            razon = InvitarAlEvento.SIN_DIA;
        } else if (conteo.pendientes() > 0) {
            // Mientras sale una tanda la consola consulta cada 5 s: no se recorre otra vez a todos los contactos del bot.
            razon = ENVIANDO;
        } else {
            try {
                personas = publico.de(eventoId);
                if (personas.isEmpty()) {
                    razon = conteo.total() > 0 ? "Ya invitaste a todas las personas que le escribieron a este número"
                            : "Nadie nuevo le escribió a este número";
                }
            } catch (ContactosDelBot.NoDisponible e) {
                razon = "No pudimos consultar quién le escribió al bot. Intenta de nuevo en un momento.";
            }
        }
        String ejemplo = personas.isEmpty() || personas.getFirst().nombre() == null || personas.getFirst().nombre().isBlank()
                ? TextoDeInvitacion.NOMBRE_DE_EJEMPLO : personas.getFirst().nombre();
        String previa = TextoDeInvitacion.armar(ejemplo, evento.nombre(), dia == null ? "día por definir" : dia).normal();
        return new Panel(razon == null, razon, numero, personas.size(), previa, resumen);
    }
}
