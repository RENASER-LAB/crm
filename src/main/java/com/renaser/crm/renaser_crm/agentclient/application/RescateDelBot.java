package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestaConContexto;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;

/**
 * Lo que intenta el bot cuando nada coincidió y el agente iba a pasar la conversación al equipo,
 * para que la persona no caiga en el «no te entendí» de siempre.
 *
 * <pre>
 *   1. evento con respuesta IA encendida  -> /agent/responder-con-contexto (solo datos del evento)
 *        responde  -> esa respuesta + botones de los flujos del evento («¿Te ayudo con algo más?»)
 *        no sabe   -> sigue
 *   2. segundo mensaje seguido sin coincidencia y el evento tiene flujos
 *        -> la lista de flujos («Ver opciones») y, después, el texto de respaldo de siempre
 *   3. nada de lo anterior -> vacío: {@link PuenteAgente} manda el respaldo de siempre
 * </pre>
 *
 * <p><b>Nada de esto cambia el bot hasta que el equipo lo pide</b>: el paso 1 exige el interruptor
 * del evento ({@code evento.respuesta_ia}, V13, apagado por defecto, en «Flujos del evento» de
 * /bot) y el paso 2, que el evento tenga respuestas de entrada activas.
 *
 * <p><b>Todo es respuesta.</b> Devuelve los envíos; quien los manda es {@link PuenteAgente}, por el
 * gate, dentro de la ventana de 24 h. En el paso 2 el último mensaje es <i>exactamente</i> el texto
 * de respaldo, como texto: así la consola sigue marcando la conversación «Pasado al equipo» (un
 * mensaje con lista se guarda con sus opciones pegadas y ya no se reconocería).
 */
@Component
public class RescateDelBot {

    private static final Logger log = LoggerFactory.getLogger(RescateDelBot.class);

    /** Mensajes seguidos sin coincidencia a partir de los cuales se ofrecen los flujos. */
    static final int FLUJOS_TRAS = 2;

    private final ObjectProvider<RespuestasBotSource> respuestas;
    private final ProximosEventosSource proximos;
    private final AgentClient agente;
    private final RecorridoBot recorrido;
    private final AgenteProperties propiedades;

    public RescateDelBot(ObjectProvider<RespuestasBotSource> respuestas, ProximosEventosSource proximos,
                         AgentClient agente, RecorridoBot recorrido, AgenteProperties propiedades) {
        this.respuestas = respuestas;
        this.proximos = proximos;
        this.agente = agente;
        this.recorrido = recorrido;
        this.propiedades = propiedades;
    }

    /**
     * @param agenteDisponible el agente contestó (aunque fuera handoff). Si está caído, la respuesta
     *                         con IA tampoco se intenta: sería otra espera para nada
     * @return los envíos, en orden, que reemplazan al respaldo de siempre; vacío si no hay rescate
     */
    public List<PeticionEnvio> rescatar(MessagingContext contexto, String mensaje,
                                            EventoInfoSource.InfoEvento info, boolean agenteDisponible) {
        if (contexto == null || contexto.evento() == null || contexto.evento().id() == null) {
            return List.of();
        }
        UUID eventoId = contexto.evento().id();
        String telefono = contexto.telefonoE164();
        EventoProximo evento = leer(() -> proximos.de(eventoId).orElse(null), null);
        if (evento == null || evento.yaPaso()) {
            return List.of();
        }
        List<RespuestaBot> entradas = leer(() -> fuente().map(f -> f.entradasDeEvento(eventoId)).orElse(List.of()),
                List.<RespuestaBot>of());

        if (agenteDisponible && evento.respuestaIa()) {
            Optional<RespuestaConContexto.Resultado> ia = leer(() -> agente.responderConContexto(
                    new RespuestaConContexto.Peticion(mensaje, ContextoAgente.construir(contexto, mensaje, info).contexto(),
                            configuradas(eventoId))), Optional.empty());
            if (ia.isPresent() && ia.get().enviable()) {
                log.info("bot.rescate.ia_respondio from={}", Telefono.enmascarar(telefono));
                recorrido.anotar(telefono, eventoId, null, RecorridoBot.Paso.IA_RESPONDIO);
                recorrido.coincidio(telefono);
                return List.of(PeticionEnvio.interactivo(contexto.asistenteId(), telefono,
                        MensajeInteractivo.conBotones(ia.get().respuesta().strip() + "\n\n" + TextosBot.ALGO_MAS,
                                OpcionesDeFlujo.botones(evento, entradas)),
                        OrigenEnvio.AGENTE));
            }
            log.info("bot.rescate.ia_no_supo from={}", Telefono.enmascarar(telefono));
            recorrido.anotar(telefono, eventoId, null, RecorridoBot.Paso.IA_NO_SUPO);
        }

        int seguidas = recorrido.sinCoincidencia(telefono);
        if (seguidas >= FLUJOS_TRAS && !entradas.isEmpty()) {
            log.info("bot.rescate.flujos_ofrecidos seguidas={} from={}", seguidas, Telefono.enmascarar(telefono));
            recorrido.anotar(telefono, eventoId, null, RecorridoBot.Paso.FLUJOS_OFRECIDOS);
            recorrido.coincidio(telefono);
            return List.of(
                    PeticionEnvio.interactivo(contexto.asistenteId(), telefono,
                            MensajeInteractivo.conLista(TextosBot.conComoElegir(TextosBot.MIENTRAS_TANTO),
                                    TextosBot.VER_OPCIONES,
                                    OpcionesDeFlujo.filas(evento, entradas)),
                            OrigenEnvio.MENU),
                    PeticionEnvio.texto(contexto.asistenteId(), telefono, propiedades.textoFallback(),
                            OrigenEnvio.FALLBACK));
        }
        return List.of();
    }

    /** El agente sí supo: la racha de «no te entendí» vuelve a cero. */
    public void coincidio(String telefono) {
        recorrido.coincidio(telefono);
    }

    /** Las respuestas activas del evento que la IA puede usar: solo las completas. */
    private List<RespuestaConContexto.Configurada> configuradas(UUID eventoId) {
        return leer(() -> fuente().map(f -> f.deEvento(eventoId)).orElse(List.of()), List.<RespuestaBot>of()).stream()
                .filter(r -> r.texto() != null && !r.texto().isBlank() && !r.texto().contains("[COMPLETAR"))
                .limit(RespuestaConContexto.MAX_RESPUESTAS)
                .map(r -> new RespuestaConContexto.Configurada(OpcionesDeFlujo.recortar(r.titulo(), 80),
                        OpcionesDeFlujo.recortar(r.texto(), 1024)))
                .toList();
    }

    private Optional<RespuestasBotSource> fuente() {
        return Optional.ofNullable(respuestas.getIfAvailable());
    }

    private static <T> T leer(Supplier<T> lectura, T siFalla) {
        try {
            return lectura.get();
        } catch (RuntimeException e) {
            log.warn("bot.rescate.lectura_fallida detalle={}", e.getMessage());
            return siFalla;
        }
    }
}
