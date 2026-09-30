package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.HallazgoPropuesto;
import com.renaser.crm.renaser_crm.campanas.revision.LandingLeida;
import com.renaser.crm.renaser_crm.campanas.revision.RevisorIa;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** {@code POST /agent/revisar-landing} en agent-service. Cualquier fallo es «no disponible», nunca una excepción. */
public class RevisorIaHttp implements RevisorIa {

    private static final Logger log = LoggerFactory.getLogger(RevisorIaHttp.class);
    private static final Locale ES = Locale.forLanguageTag("es-PE");

    private final RestClient cliente;
    private final String url;

    public RevisorIaHttp(RestClient cliente, String baseUrl) {
        this.cliente = cliente;
        this.url = baseUrl.replaceAll("/+$", "") + "/agent/revisar-landing";
    }

    @Override
    public Resultado revisar(LandingLeida landing, DatosEvento evento, List<String> yaDetectados) {
        Peticion peticion = new Peticion(
                new Evento(evento.nombre(), evento.sede(), evento.direccion(), evento.zona().getId(),
                        evento.dias().stream().map(d -> new Dia(d.id().toString(), d.fecha().toString(),
                                d.fecha().getDayOfWeek().getDisplayName(TextStyle.FULL, ES),
                                d.inicio() == null ? null : d.inicio().toString(),
                                d.fin() == null ? null : d.fin().toString())).toList()),
                landing.fragmentos().stream().map(f -> new Fragmento(f.ref(), f.texto())).toList(),
                landing.opciones(), yaDetectados);
        try {
            Respuesta r = cliente.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                    .body(peticion).retrieve().body(Respuesta.class);
            if (r == null || !r.disponible()) {
                return Resultado.noDisponible(r == null ? "respuesta vacía" : r.motivo());
            }
            return new Resultado(true,
                    r.hallazgos() == null ? List.of() : r.hallazgos().stream()
                            .map(RevisorIaHttp::hallazgo).filter(Objects::nonNull).toList(),
                    r.mapeo() == null ? List.of() : r.mapeo().stream()
                            .map(m -> new Opcion(m.etiqueta(),
                                    m.diaEventoId() == null ? null : UUID.fromString(m.diaEventoId()),
                                    m.confianza() == null ? 0 : m.confianza()))
                            .toList(),
                    null);
        } catch (RuntimeException e) {
            log.warn("revisar-landing no disponible: {}", e.toString());
            return Resultado.noDisponible("agente no disponible");
        }
    }

    private static HallazgoPropuesto hallazgo(HallazgoIa h) {
        try {
            return new HallazgoPropuesto(Hallazgo.Tipo.valueOf(h.tipo()), Hallazgo.Severidad.valueOf(h.severidad()),
                    Hallazgo.Origen.IA, h.fragmento(), h.esperado(), h.sugerencia());
        } catch (IllegalArgumentException | NullPointerException e) {
            log.warn("hallazgo del agente con tipo o severidad desconocidos: {}", h);
            return null;
        }
    }

    record Peticion(Evento evento, List<Fragmento> fragmentos, List<String> opciones, List<String> yaDetectados) {
    }

    record Evento(String nombre, String sede, String direccion, String zona, List<Dia> dias) {
    }

    record Dia(String id, String fecha, String diaSemana, String inicio, String fin) {
    }

    record Fragmento(String ref, String texto) {
    }

    record Respuesta(boolean disponible, List<HallazgoIa> hallazgos, List<MapeoIa> mapeo, String motivo) {
    }

    record HallazgoIa(String tipo, String severidad, String fragmento, String esperado, String sugerencia) {
    }

    record MapeoIa(String etiqueta, String diaEventoId, Double confianza) {
    }
}
