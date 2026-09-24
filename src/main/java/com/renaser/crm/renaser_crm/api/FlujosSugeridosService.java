package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.PlantillasDeFlujos.DatosEvento;
import com.renaser.crm.renaser_crm.api.PlantillasDeFlujos.Plantilla;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot.FlujoBorrador;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot.PasoBorrador;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * «✨ Crear flujos sugeridos» de un evento en {@code /bot}.
 *
 * <pre>
 *   datos del evento (CRM) -> PlantillasDeFlujos (6 flujos, estructura fija)
 *        -> ¿IA? /agent/bot/flujos redacta los textos   (si no contesta: los de la plantilla)
 *        -> RespuestasDelBot.crearFlujosBorrador: BORRADORES APAGADOS
 * </pre>
 *
 * <p><b>Nada sale a WhatsApp hasta que una persona revise y active.</b> Lo que el CRM no sabe queda
 * como {@code [COMPLETAR …]} y la regla de {@code RespuestasDelBot} impide activar mientras quede
 * uno. La IA no decide botones ni enlaces entre respuestas: solo el texto de cada paso.
 */
@Service
public class FlujosSugeridosService {

    private static final Logger log = LoggerFactory.getLogger(FlujosSugeridosService.class);

    /** Frases que se guardan por paso como mucho (las de la plantilla primero). */
    static final int MAX_DISPARADORES = 12;

    /** De dónde salieron los textos. */
    public enum Origen { IA, PLANTILLA }

    public record Resultado(RespuestasDelBot.FlujosCreados creados, Origen origen, int flujos) {
    }

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final EventoInfoSource info;
    private final AgentClient agente;
    private final RespuestasDelBot bot;

    public FlujosSugeridosService(EventoRepository eventos, DiaEventoRepository dias, EventoInfoSource info,
                                  AgentClient agente, RespuestasDelBot bot) {
        this.eventos = eventos;
        this.dias = dias;
        this.info = info;
        this.agente = agente;
        this.bot = bot;
    }

    /** @param conIa {@code false}: solo plantillas (no llama al agente) */
    public Resultado crear(UUID eventoId, boolean conIa) {
        Evento evento = eventos.findById(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
        DatosEvento datos = datos(evento);
        List<Plantilla> plantillas = PlantillasDeFlujos.para(datos);

        Origen origen = Origen.PLANTILLA;
        List<FlujoBorrador> flujos = plantillas.stream().map(Plantilla::flujo).toList();
        if (conIa) {
            Optional<AsistenteEquipo.FlujosRedactados> ia = agente.redactarFlujos(peticion(evento, datos, plantillas));
            if (ia.isPresent()) {
                flujos = mezclar(plantillas, ia.get());
                origen = Origen.IA;
            } else {
                log.info("bot.flujos_sugeridos.sin_ia eventoId={} - se usan las plantillas", eventoId);
            }
        }
        RespuestasDelBot.FlujosCreados creados = bot.crearFlujosBorrador(eventoId, flujos);
        return new Resultado(creados, origen, flujos.size());
    }

    /**
     * Los textos de la IA sobre la estructura de la plantilla: mismo flujo (clave), mismos botones y
     * mismo número de pasos. Un flujo que la IA no devolvió completo se queda con la plantilla. Las
     * frases de la IA se suman a las de la plantilla, sin repetir.
     */
    static List<FlujoBorrador> mezclar(List<Plantilla> plantillas, AsistenteEquipo.FlujosRedactados ia) {
        Map<String, AsistenteEquipo.FlujoRedactado> porClave = new LinkedHashMap<>();
        ia.flujos().forEach(f -> porClave.putIfAbsent(f.clave(), f));
        List<FlujoBorrador> resultado = new ArrayList<>();
        for (Plantilla p : plantillas) {
            FlujoBorrador base = p.flujo();
            AsistenteEquipo.FlujoRedactado r = porClave.get(base.clave());
            if (r == null || r.pasos().size() != base.pasos().size()) {
                resultado.add(base);
                continue;
            }
            List<PasoBorrador> pasos = new ArrayList<>();
            for (int i = 0; i < base.pasos().size(); i++) {
                PasoBorrador paso = base.pasos().get(i);
                String texto = r.pasos().get(i) == null || r.pasos().get(i).isBlank() ? paso.texto() : r.pasos().get(i).strip();
                List<String> frases = i == 0 ? sumar(paso.disparadores(), r.disparadores()) : paso.disparadores();
                pasos.add(new PasoBorrador(paso.titulo(), frases, texto, paso.botones()));
            }
            resultado.add(new FlujoBorrador(base.clave(), pasos));
        }
        return resultado;
    }

    private static List<String> sumar(List<String> base, List<String> extra) {
        Map<String, String> unicas = new LinkedHashMap<>();
        for (String d : base) {
            unicas.putIfAbsent(clave(d), d);
        }
        for (String d : extra) {
            if (d != null && !d.isBlank() && d.strip().length() <= AsistenteEquipo.MAX_DISPARADOR) {
                unicas.putIfAbsent(clave(d), d.strip());
            }
        }
        return unicas.values().stream().limit(MAX_DISPARADORES).toList();
    }

    private static String clave(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    private DatosEvento datos(Evento evento) {
        EventoInfoSource.InfoEvento extra = info.de(evento.getId()).orElse(null);
        List<PlantillasDeFlujos.Dia> suyos = dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                .map(d -> new PlantillasDeFlujos.Dia(d.getFecha(), d.getInicio(), d.getFin()))
                .toList();
        List<String> notasUbicacion = extra == null ? List.of() : extra.notas().stream()
                .filter(n -> "UBICACION".equals(n.tipo())).map(EventoInfoSource.Nota::texto).toList();
        List<String> notasHorario = extra == null ? List.of() : extra.notas().stream()
                .filter(n -> "HORARIO".equals(n.tipo())).map(EventoInfoSource.Nota::texto).toList();
        return new DatosEvento(evento.getNombre(),
                extra != null && extra.descripcion() != null ? extra.descripcion() : evento.getDescripcion(),
                evento.getSede(),
                extra != null && extra.direccion() != null ? extra.direccion() : evento.getDireccion(),
                extra != null && extra.mapsUrl() != null ? extra.mapsUrl() : evento.getMapsUrl(),
                suyos, notasUbicacion, notasHorario, evento.isInscripcionWhatsapp());
    }

    private static AsistenteEquipo.PeticionFlujos peticion(Evento evento, DatosEvento datos, List<Plantilla> plantillas) {
        String fechas = datos.dias().isEmpty() ? null : String.join("; ",
                datos.dias().stream().map(PlantillasDeFlujos::diaLegible).toList());
        var e = new AsistenteEquipo.EventoRedaccion(evento.getNombre(), fechas, datos.sede(), datos.direccion());
        List<AsistenteEquipo.FlujoPedido> flujos = plantillas.stream()
                .map(p -> new AsistenteEquipo.FlujoPedido(p.flujo().clave(), p.titulo(), p.objetivo(),
                        p.objetivos().stream().map(AsistenteEquipo.PasoPedido::new).toList()))
                .toList();
        String descripcion = datos.descripcion() == null ? null
                : datos.descripcion().strip().substring(0, Math.min(1000, datos.descripcion().strip().length()));
        return new AsistenteEquipo.PeticionFlujos(e, descripcion, flujos);
    }
}
