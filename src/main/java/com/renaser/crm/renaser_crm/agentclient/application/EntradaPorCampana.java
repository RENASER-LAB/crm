package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Origen;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.domain.TextoBaja;

/**
 * El primer mensaje que llega con el enlace de WhatsApp de una campaña o variante:
 * {@code «Hola, quiero info de Riqueza (c:7k2m9qxa)»} (contrato de texto nuevo,
 * {@code specs/001-campanas-landing-html/contracts/bot-texto-campana.md}).
 *
 * <pre>
 *   pausa -> (slug) InscripcionPorWhatsApp -> (c:…) ESTE PASO -> MenuDelBot -> agente
 * </pre>
 *
 * <p>Va <b>después</b> de la inscripción por {@code (slug)}, que es contrato y no cambia: un texto
 * con los dos sufijos lo atiende el slug. Y <b>antes</b> del menú, porque un saludo con código no
 * es un saludo cualquiera: dice de qué campaña viene la persona.
 *
 * <p>Con un código conocido: anota a la persona como interesada con su campaña y variante, anota
 * el paso {@code CAMPANA_ENTRADA} del recorrido y la manda a la ruta de la campaña (o a la tarjeta
 * del evento si la ruta está apagada). Un código desconocido se trata como un mensaje sin código:
 * sigue el flujo de siempre (FR-026).
 *
 * <p><b>Interruptor.</b> Con {@code renaser.campanas.bot=false} no hace nada, ni siquiera mira el
 * texto: {@code (c:…)} cae en el menú o en una respuesta general, como antes de esta funcionalidad.
 * Y nunca escribe primero: solo contesta al mensaje que la persona acaba de mandar (FR-023).
 */
@Component
public class EntradaPorCampana {

    private static final Logger log = LoggerFactory.getLogger(EntradaPorCampana.class);

    private final OrigenDelContacto origenes;
    private final InteresadosSink interesados;
    private final RecorridoBot recorrido;
    private final MenuDelBot menu;
    private final boolean activo;

    @Autowired
    public EntradaPorCampana(OrigenDelContacto origenes, InteresadosSink interesados, RecorridoBot recorrido,
                             MenuDelBot menu, @Value("${renaser.campanas.bot:false}") boolean activo) {
        this.origenes = origenes;
        this.interesados = interesados;
        this.recorrido = recorrido == null ? RecorridoBot.NINGUNO : recorrido;
        this.menu = menu;
        this.activo = activo;
    }

    /** @return {@code true} si contestó; entonces nadie más debe responder a este mensaje. */
    public boolean atender(MensajeEntranteRecibido mensaje) {
        if (!activo || mensaje.tipo() != TipoMensaje.TEXTO || mensaje.texto() == null
                || TextoBaja.pideBaja(mensaje.texto())) {
            return false;
        }
        Optional<String> codigo = OrigenDelContacto.codigoEn(mensaje.texto());
        if (codigo.isEmpty()) {
            return false;
        }
        Optional<Origen> origen = resolver(mensaje).filter(o -> o.fuente() == OrigenDelContacto.Fuente.CODIGO);
        if (origen.isEmpty()) {
            log.info("bot.campana.codigo_desconocido codigo={} from={}", codigo.get(),
                    Telefono.enmascarar(mensaje.telefono()));
            return false;
        }
        Origen o = origen.get();
        // Tocó el enlace de una campaña de este evento: tan tibio como elegirlo en el menú.
        interesados.registrar(mensaje.telefono(), o.eventoId(), InteresadosSink.ORIGEN_MENU,
                InteresadosSink.Temperatura.TIBIO, null, o.campanaId(), o.varianteId());
        recorrido.anotar(mensaje.telefono(), o.eventoId(), null, RecorridoBot.Paso.CAMPANA_ENTRADA,
                o.campanaId(), o.varianteId());
        menu.entrarPorCampana(mensaje, o);
        return true;
    }

    /** Si la base no contesta, como un código desconocido: la persona recibe el flujo de siempre. */
    private Optional<Origen> resolver(MensajeEntranteRecibido mensaje) {
        try {
            return origenes.resolver(mensaje.telefono(), mensaje.texto());
        } catch (RuntimeException e) {
            log.warn("bot.campana.origen_fallido detalle={}", e.getMessage());
            return Optional.empty();
        }
    }
}
