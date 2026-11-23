package com.renaser.crm.renaser_crm.invitaciones.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc;
import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc.Pendiente;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Le pide al bot, por tandas, las invitaciones pendientes (FR-006) por el mismo camino de la spec 026
 * ({@code POST /v1/interes}). El id de la invitación es el {@code interes_mensaje_id}: es la clave de idempotencia, así
 * que reintentar nunca duplica el mensaje. El bot decide si sale plantilla, mensaje o nada; aquí solo se anota qué dijo.
 */
@Service
public class EnviarInvitaciones {

    private static final Logger log = LoggerFactory.getLogger(EnviarInvitaciones.class);

    public static final String VERSION_DE_LA_EVIDENCIA = "invitacion-v1";
    public static final String TEXTO_DE_LA_EVIDENCIA =
            "Escribió al número de WhatsApp de la marca; invitación a un evento (regla del 23/11/2026)";
    public static final String ORIGEN = "ESCRIBIO_AL_NUMERO";
    /** Cuando el bot dice «fuera de horario» sin decir cuándo vuelve. */
    private static final Duration ESPERA_SIN_FECHA = Duration.ofMinutes(15);

    private final InvitacionesJdbc jdbc;
    private final InteresAlBot bot;
    private final int lote;

    public EnviarInvitaciones(InvitacionesJdbc jdbc, InteresAlBot bot,
                              @Value("${renaser.invitaciones.lote:20}") int lote) {
        this.jdbc = jdbc;
        this.bot = bot;
        this.lote = lote;
    }

    /** @return cuántas invitaciones se le pidieron al bot en esta vuelta */
    public int enviar(Instant ahora) {
        int pedidas = 0;
        for (Pendiente p : jdbc.pendientes(ahora, lote)) {
            try {
                pedidas += enviarUna(p, ahora) ? 1 : 0;
            } catch (InteresAlBot.NoDisponible e) {
                // El bot no contesta: sigue PENDIENTE con la misma clave y no se le insiste a las demás en esta vuelta.
                log.warn("invitacion.bot_no_disponible causa={}", e.getMessage());
                break;
            } catch (RuntimeException e) {
                // Un error inesperado no puede tapar la tanda: esa invitación espera y las demás siguen.
                log.warn("invitacion.envio_fallo id={} causa={}", p.id(), e.toString());
                jdbc.reprogramar(p.id(), ahora.plus(ESPERA_SIN_FECHA), "error_interno", ahora);
            }
        }
        return pedidas;
    }

    private boolean enviarUna(Pendiente p, Instant ahora) {
        if (jdbc.estaInscrito(p.eventoId(), p.telefono())) {
            jdbc.noEnviada(p.id(), null, "ya_inscrita", ahora);
            return false;
        }
        if (jdbc.tieneBaja(p.telefono())) {
            jdbc.noEnviada(p.id(), null, "baja", ahora);
            return false;
        }
        var evento = jdbc.evento(p.eventoId()).orElse(null);
        var campana = jdbc.campanaActivaPorCodigo(p.eventoId(), p.campanaCodigo()).orElse(null);
        if (evento == null || campana == null) {
            jdbc.noEnviada(p.id(), null, "sin_campana_activa", ahora);
            return false;
        }
        var dia = jdbc.proximoDia(evento, ahora).orElse(null);
        if (dia == null) {
            jdbc.noEnviada(p.id(), null, "sin_dia", ahora);
            return false;
        }
        String diaTexto = TextoDeInvitacion.dia(dia);
        var texto = TextoDeInvitacion.armar(p.nombre(), evento.nombre(), diaTexto);
        var ofrecido = new InteresAlBot.EventoOfrecido(evento.id(), campana.codigo(), evento.nombre(), diaTexto,
                TextoDeInteres.precio(campana.precio(), campana.moneda()), "DATOS");
        var consentimiento = new InteresAlBot.ConsentimientoAceptado(VERSION_DE_LA_EVIDENCIA, TEXTO_DE_LA_EVIDENCIA,
                p.creadoEn().atOffset(ZoneOffset.UTC).toString(), ORIGEN);
        String nombre = p.nombre() == null || p.nombre().isBlank() ? texto.variables().get("1") : p.nombre().strip();
        var solicitud = new InteresAlBot.Solicitud(p.cuentaId(), p.telefono().replace("+", ""), nombre, p.id(),
                List.of(ofrecido), new InteresAlBot.Plantilla(texto.plantilla(), texto.idioma(), texto.variables()),
                texto.normal(), consentimiento);
        InteresAlBot.Respuesta r = bot.pedir(solicitud);
        anotar(p, r, ahora);
        return true;
    }

    private void anotar(Pendiente p, InteresAlBot.Respuesta r, Instant ahora) {
        if (r.esReprogramable()) {
            Instant desde = r.retryAfter() != null && r.retryAfter().isAfter(ahora) ? r.retryAfter()
                    : ahora.plus(ESPERA_SIN_FECHA);
            jdbc.reprogramar(p.id(), desde, r.motivo(), ahora);
            return;
        }
        switch (r.resultado()) {
            case PLANTILLA, MENSAJE -> jdbc.enviada(p.id(), r.resultado().name(), r.envioId(), ahora);
            case OMITIDO_YA_CONVERSA, SUPRIMIDO, RECHAZADO ->
                    jdbc.noEnviada(p.id(), r.resultado().name(), r.motivo(), ahora);
        }
    }
}
