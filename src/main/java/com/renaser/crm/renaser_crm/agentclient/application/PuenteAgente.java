package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PausaDelBot;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.domain.TextoBaja;

/**
 * El puente entre un mensaje entrante y el agente.
 *
 * <pre>
 *   MensajeEntranteRecibido -> inscripción por chat (P2)
 *        -> enlace (c:…) de una campaña (EntradaPorCampana, solo con renaser.campanas.bot)
 *        -> menú / botones bot:… / respuestas configuradas (MenuDelBot)
 *        -> contexto -> POST /agent/invoke (5 s)
 *        -> si falla o handoff -> RescateDelBot (IA con datos del evento / flujos) -> fallback fijo
 *        -> PolicyGate -> WhatsAppGateway
 * </pre>
 *
 * <p>Tres cosas que este puente <b>no</b> hace, y son las que mantienen sana la autoridad:
 * no ejecuta las {@code acciones[]} que propone el modelo (las entrega a P2 para que valide),
 * no manda WhatsApp por su cuenta (pasa por {@code MensajeriaSaliente}, y por tanto por el
 * gate), y no pasa botones ni Flows por el modelo: los botones del menú ({@code bot:…}) los
 * atiende {@link MenuDelBot}, y {@code CONFIRMO}/{@code NO_PODRE} y los Flows ya tienen su camino.
 */
@Component
public class PuenteAgente {

    private static final Logger log = LoggerFactory.getLogger(PuenteAgente.class);

    private final AgentClient agente;
    private final MessagingContextSource contextos;
    private final MensajeriaSaliente mensajeria;
    private final AgentActionSink acciones;
    private final AgenteProperties propiedades;
    private final com.renaser.crm.renaser_crm.observabilidad.CanalMetricas metricas;
    private final EventoInfoSource infoEventos;
    private final InscripcionPorChat inscripcion;
    private final MenuDelBot menu;
    private final RescateDelBot rescate;
    /** {@code null} en pruebas antiguas: sin interruptor, el bot contesta. */
    private final PausaDelBot pausa;
    /** {@code null} en pruebas antiguas: sin campañas (V17), {@code (c:…)} sigue el flujo de siempre. */
    private final EntradaPorCampana entradaPorCampana;

    /** Sin rescate (lo de antes de V13): si el agente no sabe, el respaldo de siempre. */
    public PuenteAgente(AgentClient agente,
                        MessagingContextSource contextos,
                        MensajeriaSaliente mensajeria,
                        AgentActionSink acciones,
                        AgenteProperties propiedades,
                        com.renaser.crm.renaser_crm.observabilidad.CanalMetricas metricas,
                        EventoInfoSource infoEventos,
                        InscripcionPorChat inscripcion,
                        MenuDelBot menu) {
        this(agente, contextos, mensajeria, acciones, propiedades, metricas, infoEventos, inscripcion, menu, null, null);
    }

    /** Sin la entrada por campaña (lo de antes de V17). */
    public PuenteAgente(AgentClient agente,
                        MessagingContextSource contextos,
                        MensajeriaSaliente mensajeria,
                        AgentActionSink acciones,
                        AgenteProperties propiedades,
                        com.renaser.crm.renaser_crm.observabilidad.CanalMetricas metricas,
                        EventoInfoSource infoEventos,
                        InscripcionPorChat inscripcion,
                        MenuDelBot menu,
                        RescateDelBot rescate,
                        PausaDelBot pausa) {
        this(agente, contextos, mensajeria, acciones, propiedades, metricas, infoEventos, inscripcion, menu, rescate,
                pausa, null);
    }

    @Autowired
    public PuenteAgente(AgentClient agente,
                        MessagingContextSource contextos,
                        MensajeriaSaliente mensajeria,
                        AgentActionSink acciones,
                        AgenteProperties propiedades,
                        com.renaser.crm.renaser_crm.observabilidad.CanalMetricas metricas,
                        EventoInfoSource infoEventos,
                        InscripcionPorChat inscripcion,
                        MenuDelBot menu,
                        RescateDelBot rescate,
                        PausaDelBot pausa,
                        EntradaPorCampana entradaPorCampana) {
        this.agente = agente;
        this.contextos = contextos;
        this.mensajeria = mensajeria;
        this.acciones = acciones;
        this.propiedades = propiedades;
        this.metricas = metricas;
        this.infoEventos = infoEventos;
        this.inscripcion = inscripcion;
        this.menu = menu;
        this.rescate = rescate;
        this.pausa = pausa;
        this.entradaPorCampana = entradaPorCampana;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alRecibirMensaje(MensajeEntranteRecibido evento) {
        // Turno del mensaje entrante: cada respuesta recibe una clave estable respuesta:<wamid>:<n>.
        com.renaser.crm.renaser_crm.whatsapp.ClaveDeEnvio.atenderEnTurno(evento.providerMessageId(), () -> atender(evento));
    }

    private void atender(MensajeEntranteRecibido evento) {
        // Bot en pausa (/bot): el mensaje ya está guardado y se ve en /conversaciones; solo no se
        // contesta. La baja y los botones de plantilla no pasan por aquí y siguen igual.
        if (pausa != null && pausa.enPausa()) {
            log.info("bot.pausado tipo={} from={}", evento.tipo(), Telefono.enmascarar(evento.telefono()));
            return;
        }
        if (esInscripcion(evento)) {
            return;
        }
        // El enlace (c:…) de una campaña: después del (slug), que es contrato y gana si vienen los
        // dos, y antes del menú. Con renaser.campanas.bot=false no hace nada.
        if (entradaPorCampana != null && entradaPorCampana.atender(evento)) {
            return;
        }
        // Lo determinista antes que el modelo: el menú, sus botones y lo que el equipo dejó
        // respondido. También atiende a quien todavía no es asistente, que al agente no llega.
        if (menu.atender(evento)) {
            return;
        }
        if (!mereceAgente(evento)) {
            return;
        }
        Optional<MessagingContext> contexto = contextos.loadForMessaging(evento.asistenteId());
        if (contexto.isEmpty()) {
            log.warn("agent.sin_contexto asistenteId={} - no se invoca al agente", evento.asistenteId());
            return;
        }

        EventoInfoSource.InfoEvento info = infoEventos.de(contexto.get().evento().id()).orElse(null);
        AgentRequest peticion = ContextoAgente.construir(contexto.get(), evento.texto(), info);
        Optional<AgentResult> resultado = agente.invoke(peticion);

        entregarAcciones(resultado, contexto.get(), peticion.threadId());
        responder(resultado, contexto.get(), peticion.threadId(), info, evento.texto());
    }

    /**
     * Quien escribe con el enlace de un evento (o está a mitad de inscribirse) lo atiende P2 de
     * forma determinista, no el modelo: inscribir a alguien no se interpreta. Va antes que el
     * agente porque es justo el caso del número que todavía no es asistente.
     */
    private boolean esInscripcion(MensajeEntranteRecibido evento) {
        if (evento.tipo() != TipoMensaje.TEXTO || evento.texto() == null || TextoBaja.pideBaja(evento.texto())) {
            return false;
        }
        return inscripcion.atender(evento.telefono(), evento.texto())
                .map(r -> {
                    mensajeria.enviar(PeticionEnvio.texto(r.asistenteId(), evento.telefono(), r.texto(),
                            OrigenEnvio.INSCRIPCION));
                    return true;
                })
                .orElse(false);
    }

    /**
     * Sólo el texto libre llega al agente.
     *
     * <p>Un botón {@code CONFIRMO} o un Flow ya publicaron su evento de dominio y P2 se ocupa;
     * pasarlos también por el modelo produciría una segunda respuesta redundante. Y el texto de
     * baja es determinista por ley, no interpretable.
     */
    private boolean mereceAgente(MensajeEntranteRecibido evento) {
        if (evento.tipo() != TipoMensaje.TEXTO) {
            return false;
        }
        if (evento.texto() == null || evento.texto().isBlank()) {
            return false;
        }
        if (TextoBaja.pideBaja(evento.texto())) {
            return false;
        }
        if (evento.asistenteId() == null) {
            log.info("agent.omitido motivo=sin_asistente from={}", Telefono.enmascarar(evento.telefono()));
            return false;
        }
        return true;
    }

    /**
     * Las acciones se <b>proponen</b>, nunca se ejecutan aquí. P2 valida contra el estado
     * actual, ejecuta y audita. Ni siquiera se filtran por plausibilidad: eso también es
     * autoridad de dominio.
     */
    private void entregarAcciones(Optional<AgentResult> resultado, MessagingContext contexto, String threadId) {
        resultado.filter(r -> r.acciones() != null && !r.acciones().isEmpty())
                .ifPresent(r -> {
                    log.info("agent.acciones.propuestas threadId={} cantidad={}", threadId, r.acciones().size());
                    acciones.proponer(contexto.asistenteId(), r.acciones(), threadId);
                });
    }

    /**
     * Regla del contrato: si {@code handoff}, la respuesta del modelo <b>no se envía</b> —viene
     * vacía por definición— y responde el fallback. Lo mismo si el agente no contestó.
     */
    private void responder(Optional<AgentResult> resultado, MessagingContext contexto, String threadId,
                           EventoInfoSource.InfoEvento info, String mensaje) {
        String texto;
        OrigenEnvio origen;

        if (resultado.isPresent() && RespuestaAgente.tieneRespuestaEnviable(resultado.get())) {
            texto = resultado.get().respuesta();
            origen = OrigenEnvio.AGENTE;
            if (rescate != null) {
                rescate.coincidio(contexto.telefonoE164());
            }
        } else {
            // Antes del respaldo fijo: la IA con los datos del evento (si el evento la tiene encendida)
            // o, tras varios «no te entendí», los flujos del evento para seguir tocando en vez de escribir.
            java.util.List<PeticionEnvio> rescatado = rescate == null ? java.util.List.of()
                    : rescate.rescatar(contexto, mensaje, info, resultado.isPresent());
            if (!rescatado.isEmpty()) {
                for (PeticionEnvio envio : rescatado) {
                    if (envio.origen() == OrigenEnvio.FALLBACK) {
                        metricas.agenteFallback();
                    }
                    log.info("agent.rescate threadId={} origen={}", threadId, envio.origen());
                    mensajeria.enviar(envio);
                }
                return;
            }
            texto = propiedades.textoFallback();
            origen = OrigenEnvio.FALLBACK;
            metricas.agenteFallback();
            if (resultado.isPresent() && resultado.get().handoff()) {
                log.info("agent.invoke.handoff threadId={}", threadId);
            } else {
                log.info("agent.fallback.used threadId={} motivo={}", threadId,
                        resultado.isEmpty() ? "agente_no_disponible" : "respuesta_vacia");
            }
        }

        // También el fallback pasa por el gate: no puede saltarse consentimiento, supresión,
        // tope ni ventana sólo por ser un texto fijo.
        PeticionEnvio.Ubicacion pin = origen == OrigenEnvio.AGENTE ? pinDelLugar(resultado.get(), contexto, info) : null;
        mensajeria.enviar(pin == null
                ? PeticionEnvio.texto(contexto.asistenteId(), contexto.telefonoE164(), texto, origen)
                : PeticionEnvio.textoConUbicacion(contexto.asistenteId(), contexto.telefonoE164(), texto, pin, origen));
    }

    /**
     * A «¿dónde es?» el bot contesta con la dirección y el enlace; el pin va detrás, porque es lo
     * que WhatsApp dibuja como mapa. Solo si la respuesta de verdad da el lugar: sobre un evento que
     * ya pasó el agente no lo da, y entonces tampoco hay pin.
     */
    public static PeticionEnvio.Ubicacion pinDelLugar(AgentResult resultado, MessagingContext contexto,
                                               EventoInfoSource.InfoEvento info) {
        if (info == null || !info.tieneCoordenadas() || !"CONSULTAR_UBICACION".equals(resultado.intencion())) {
            return null;
        }
        String respuesta = resultado.respuesta();
        boolean daElLugar = (info.mapsUrl() != null && respuesta.contains(info.mapsUrl()))
                || (info.direccion() != null && respuesta.contains(info.direccion()));
        if (!daElLugar) {
            return null;
        }
        String nombre = contexto.evento() == null ? null : contexto.evento().nombre();
        return new PeticionEnvio.Ubicacion(info.lat(), info.lng(), nombre);
    }
}
