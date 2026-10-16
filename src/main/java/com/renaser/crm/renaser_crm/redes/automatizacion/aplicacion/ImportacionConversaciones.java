package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.PorteroApi;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * «Traer conversaciones recientes» (specs/014): le pide al portero leer de Meta los mensajes directos recientes de una
 * cuenta conectada y dejarlos en la Bandeja como historia importada. El CRM es dueño de las credenciales y el portero
 * habla con Meta: aquí no se toca Meta ni se manda el token; solo se avisa al portero, que ya lo tiene cifrado.
 *
 * <p>Solo lectura: funciona con la cuenta apagada y nunca dispara reglas, bot, respuestas ni envíos. Todo fallo vuelve
 * como un aviso en lenguaje simple (nunca el texto de Meta ni un token) para que la consola lo muestre.
 */
@Service
public class ImportacionConversaciones {

    private static final Logger log = LoggerFactory.getLogger(ImportacionConversaciones.class);

    /** {@code estado}: OK, ERROR o ESPERA (se importó hace un momento). */
    public record Resultado(String estado, int conversaciones, int mensajesNuevos, int mensajesRepetidos, String aviso) {
    }

    private final RepositorioRedes repositorio;
    private final PorteroApi portero;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;

    public ImportacionConversaciones(RepositorioRedes repositorio, PorteroApi portero, AuditoriaService auditoria,
                                     ObjectMapper json) {
        this.repositorio = repositorio;
        this.portero = portero;
        this.auditoria = auditoria;
        this.json = json;
    }

    public Resultado importar(UUID id) {
        Cuenta c = repositorio.cuenta(id).filter(x -> !x.tombstone())
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta ya no existe."));
        if ("REQUIERE_RECONEXION".equals(c.estado())) {
            return error("Esta cuenta necesita reconectarse antes de traer sus conversaciones.");
        }
        Resultado r;
        try {
            r = leer(portero.importarRecientes(c.sourceId()));
        } catch (PorteroApi.NoDisponible e) {
            log.warn("redes.historial: el portero no respondió para {}", c);
            return error("El servicio de redes no responde ahora mismo. Vuelve a intentarlo en un momento.");
        }
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("red", c.red());
        detalle.put("usuario", c.usuario());
        detalle.put("estado", r.estado());
        detalle.put("conversaciones", r.conversaciones());
        detalle.put("mensajesNuevos", r.mensajesNuevos());
        auditoria.registrar(ConexionCuentas.ACTOR, Acciones.RED_CUENTA_HISTORIAL, ConexionCuentas.ENTIDAD, c.id(), null,
                json.writeValueAsString(detalle));
        return r;
    }

    private static Resultado error(String aviso) {
        return new Resultado("ERROR", 0, 0, 0, aviso);
    }

    private static Resultado leer(JsonNode p) {
        String estado = p.path("estado").asString("ERROR");
        String aviso = p.path("aviso").isString() ? p.path("aviso").asString() : null;
        if (!estado.equals("OK") && !estado.equals("ESPERA") && aviso == null) {
            aviso = "No se pudieron traer las conversaciones. Vuelve a intentarlo en un momento.";
        }
        return new Resultado(estado, p.path("conversaciones").asInt(0), p.path("mensajes_nuevos").asInt(0),
                p.path("mensajes_repetidos").asInt(0), aviso);
    }
}
