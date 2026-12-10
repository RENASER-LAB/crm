package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.dominio.ValoresDeVariables;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc.Pendiente;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.JsonDeDifusion;
import com.renaser.crm.renaser_crm.invitaciones.OfertaDeInvitacion;
import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Le pide al bot, por tandas, los envíos pendientes de las difusiones (FR-010, FR-012, FR-014) por {@code POST /v1/difusion}.
 * El id del envío es la clave de idempotencia y el permiso va congelado en la fila, así que reintentar manda siempre la misma
 * clave y el mismo cuerpo y nunca duplica el mensaje. El bot decide si sale la plantilla, nada, o si se reintenta; aquí solo
 * se anota qué dijo. Antes de pedir se mira dos cosas que pueden haber cambiado desde que se confirmó: que la persona no haya
 * pedido la baja y que la plantilla siga aprobada (si no, lo pendiente de esa difusión se cierra con ese motivo).
 */
@Service
public class EnviarDifusiones {

    private static final Logger log = LoggerFactory.getLogger(EnviarDifusiones.class);

    public static final String PLANTILLA_NO_APROBADA = "plantilla_no_aprobada";
    /** Cuando el bot dice «fuera de horario» sin decir cuándo vuelve. */
    private static final Duration ESPERA_SIN_FECHA = Duration.ofMinutes(15);

    private final DifusionesJdbc jdbc;
    private final JsonDeDifusion json;
    private final DifusionAlBot bot;
    private final InteresAlBot interes;
    private final OfertaDeInvitacion ofertas;
    private final ElegirPlantilla plantillas;
    private final int lote;

    public EnviarDifusiones(DifusionesJdbc jdbc, JsonDeDifusion json, DifusionAlBot bot, InteresAlBot interes,
                            OfertaDeInvitacion ofertas, ElegirPlantilla plantillas,
                            @Value("${renaser.difusiones.lote:20}") int lote) {
        this.interes = interes;
        this.ofertas = ofertas;
        this.jdbc = jdbc;
        this.json = json;
        this.bot = bot;
        this.plantillas = plantillas;
        this.lote = lote;
    }

    /** Lo que se averiguó de la plantilla de una difusión en esta vuelta: sigue aprobada, ya no, o no se pudo saber. */
    private sealed interface Vigencia permits Vigente, Perdida, Incierta { }

    private record Vigente(Aprobada plantilla) implements Vigencia { }

    private record Perdida() implements Vigencia { }

    private record Incierta() implements Vigencia { }

    /** @return cuántos envíos se le pidieron al bot en esta vuelta */
    public int enviar(Instant ahora) {
        int pedidos = 0;
        Map<UUID, Vigencia> vigencias = new HashMap<>();
        Set<UUID> cerradas = new HashSet<>();
        for (Pendiente p : jdbc.pendientes(ahora, lote)) {
            if (cerradas.contains(p.difusionId())) {
                continue;
            }
            try {
                pedidos += enviarUno(p, ahora, vigencias, cerradas) ? 1 : 0;
            } catch (DifusionAlBot.NoDisponible | InteresAlBot.NoDisponible e) {
                // El bot no contesta: sigue PENDIENTE con la misma clave y no se le insiste a los demás en esta vuelta.
                log.warn("difusion.bot_no_disponible causa={}", e.getMessage());
                break;
            } catch (RuntimeException e) {
                // Un error inesperado no puede tapar la tanda: ese envío espera y los demás siguen.
                log.warn("difusion.envio_fallo id={} causa={}", p.id(), e.toString());
                jdbc.reprogramar(p.id(), ahora.plus(ESPERA_SIN_FECHA), "error_interno", ahora);
            }
        }
        return pedidos;
    }

    private boolean enviarUno(Pendiente p, Instant ahora, Map<UUID, Vigencia> vigencias, Set<UUID> cerradas) {
        if (jdbc.tieneBaja(p.telefono())) {
            jdbc.noEnviado(p.id(), null, "baja", ahora);
            return false;
        }
        Vigencia vigencia = vigencias.computeIfAbsent(p.difusionId(), d -> vigencia(p));
        switch (vigencia) {
            case Incierta i -> {
                return false; // no se pudo mirar Meta: espera a la siguiente vuelta, sin cerrar nada
            }
            case Perdida l -> {
                int cerrados = jdbc.cerrarPendientes(p.difusionId(), PLANTILLA_NO_APROBADA, ahora);
                cerradas.add(p.difusionId());
                log.info("difusion.plantilla_no_aprobada difusion={} cerrados={}", p.difusionId(), cerrados);
                return false;
            }
            case Vigente v -> {
                return pedir(p, v.plantilla(), ahora);
            }
        }
    }

    private Vigencia vigencia(Pendiente p) {
        try {
            Optional<Aprobada> vigente = plantillas.vigente(p.cuentaId(), p.plantilla(), p.idioma());
            return vigente.<Vigencia>map(Vigente::new).orElseGet(Perdida::new);
        } catch (RuntimeException e) {
            log.warn("difusion.plantillas_no_disponibles difusion={} causa={}", p.difusionId(), e.getMessage());
            return new Incierta();
        }
    }

    private boolean pedir(Pendiente p, Aprobada plantilla, Instant ahora) {
        if (p.eventoId() != null) {
            return pedirInvitacion(p, ahora);
        }
        Map<String, String> valores;
        try {
            valores = ValoresDeVariables.de(json.mapa(p.variables()), p.respaldoNombre(), plantilla.variables()).para(p.nombre(), p.telefono());
        } catch (ValoresDeVariables.Invalidos e) {
            jdbc.noEnviado(p.id(), null, "variables_invalidas", ahora);
            return false;
        }
        var consentimiento = new DifusionAlBot.Consentimiento(p.origen(), p.permisoTexto(), p.permisoVersion(),
                p.permisoAceptadoEn().toString(), json.mapa(p.evidencia()));
        var solicitud = new DifusionAlBot.Solicitud(p.cuentaId(), p.telefono().replace("+", ""), p.nombre(), p.id(),
                new DifusionAlBot.Plantilla(p.plantilla(), p.idioma(), valores), consentimiento, categoriaDeMeta(plantilla.categoria()));
        anotar(p, bot.pedir(solicitud), ahora);
        return true;
    }

    /** La categoría de la consola (UTILIDAD, MARKETING, AUTENTICACION) con el nombre que usa Meta y el bot; nula si no se reconoce. */
    static String categoriaDeMeta(String categoria) {
        if (categoria == null) {
            return null;
        }
        return switch (categoria.strip().toUpperCase(java.util.Locale.ROOT)) {
            case "MARKETING" -> "MARKETING";
            case "UTILIDAD" -> "UTILITY";
            case "AUTENTICACION" -> "AUTHENTICATION";
            default -> null;
        };
    }

    /**
     * La plantilla {@code invitacion_evento} sale por {@code POST /v1/interes}, el camino de las invitaciones, con la campaña
     * del evento: así el botón «Sí, inscribirme» inscribe en ella. El permiso es el de la difusión, con su evidencia.
     */
    private boolean pedirInvitacion(Pendiente p, Instant ahora) {
        OfertaDeInvitacion.Oferta oferta;
        try {
            oferta = ofertas.de(p.eventoId(), p.campanaCodigo(), ahora);
        } catch (OfertaDeInvitacion.SinOferta e) {
            jdbc.noEnviado(p.id(), null, e.codigo().equals("sin_dia") ? "sin_dia" : "sin_campana_activa", ahora);
            return false;
        }
        var texto = TextoDeInvitacion.armar(p.nombre(), oferta.nombreEvento(), oferta.diaTexto());
        var consentimiento = new InteresAlBot.ConsentimientoAceptado(p.permisoVersion(), p.permisoTexto(),
                p.permisoAceptadoEn().toString(), p.origen(), json.mapa(p.evidencia()));
        String nombre = p.nombre() == null || p.nombre().isBlank() ? texto.variables().get("1") : p.nombre().strip();
        var solicitud = new InteresAlBot.Solicitud(p.cuentaId(), p.telefono().replace("+", ""), nombre, p.id(),
                List.of(oferta.evento()), new InteresAlBot.Plantilla(texto.plantilla(), texto.idioma(), texto.variables()),
                texto.normal(), consentimiento);
        anotar(p, interes.pedir(solicitud), ahora);
        return true;
    }

    private void anotar(Pendiente p, InteresAlBot.Respuesta r, Instant ahora) {
        if (r.esReprogramable()) {
            Instant desde = r.retryAfter() != null && r.retryAfter().isAfter(ahora) ? r.retryAfter() : ahora.plus(ESPERA_SIN_FECHA);
            jdbc.reprogramar(p.id(), desde, r.motivo(), ahora);
            return;
        }
        switch (r.resultado()) {
            case PLANTILLA, MENSAJE -> jdbc.enviado(p.id(), r.resultado().name(), r.envioId(), ahora);
            case OMITIDO_YA_CONVERSA, SUPRIMIDO, RECHAZADO -> jdbc.noEnviado(p.id(), r.resultado().name(), r.motivo(), ahora);
        }
    }
}
