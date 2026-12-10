package com.renaser.crm.renaser_crm.invitaciones;

import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Lo que se ofrece en una invitación a un evento: el evento, su campaña activa con código y su próximo día, armado como lo
 * pide {@code POST /v1/interes}. Lo comparten {@code EnviarInvitaciones} y las difusiones de la plantilla
 * {@code invitacion_evento} (spec 046), para que «Sí, inscribirme» inscriba en la campaña del evento de la misma manera.
 */
@Component
public class OfertaDeInvitacion {

    /** El evento no se puede ofrecer; {@code codigo} es estable: {@code evento_no_encontrado}, {@code sin_campana_activa} o {@code sin_dia}. */
    public static final class SinOferta extends RuntimeException {
        private final String codigo;

        public SinOferta(String codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }

        public String codigo() {
            return codigo;
        }
    }

    public static final String SIN_CAMPANA = "El evento no tiene una campaña activa";
    public static final String SIN_DIA = "El evento no tiene un día por delante";

    /** @param nombreEvento el nombre del evento; @param diaTexto «sáb 28/11 17:00»; @param campanaCodigo la campaña por la que se invita */
    public record Oferta(InteresAlBot.EventoOfrecido evento, String nombreEvento, String diaTexto, String campanaCodigo) {
    }

    private final InvitacionesJdbc jdbc;

    public OfertaDeInvitacion(InvitacionesJdbc jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param campanaCodigo la campaña ya elegida (debe seguir ACTIVA); nulo = la campaña activa más antigua con código
     * @throws SinOferta si el evento no existe, no tiene campaña activa o no tiene un día por delante
     */
    public Oferta de(UUID eventoId, String campanaCodigo, Instant ahora) {
        var evento = jdbc.evento(eventoId).orElseThrow(() -> new SinOferta("evento_no_encontrado", "Evento no encontrado"));
        var campana = (campanaCodigo == null ? jdbc.campanaActiva(eventoId) : jdbc.campanaActivaPorCodigo(eventoId, campanaCodigo))
                .orElseThrow(() -> new SinOferta("sin_campana_activa", SIN_CAMPANA));
        var dia = jdbc.proximoDia(evento, ahora).orElseThrow(() -> new SinOferta("sin_dia", SIN_DIA));
        String diaTexto = TextoDeInvitacion.dia(dia);
        var ofrecido = new InteresAlBot.EventoOfrecido(evento.id(), campana.codigo(), evento.nombre(), diaTexto,
                TextoDeInteres.precio(campana.precio(), campana.moneda()), "DATOS");
        return new Oferta(ofrecido, evento.nombre(), diaTexto, campana.codigo());
    }
}
