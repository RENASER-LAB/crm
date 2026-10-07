package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import java.time.LocalTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * {@code POST /agent/redactar-flyer} en agent-service ({@code contracts/openapi-agent.yaml}). Igual
 * que {@code RevisorIaHttp}: cualquier fallo —tiempo agotado, agente caído, respuesta vacía o rota—
 * es «no disponible», nunca una excepción.
 */
public class RedactorFlyerHttp implements RedactorFlyer {

    private static final Logger log = LoggerFactory.getLogger(RedactorFlyerHttp.class);

    private final RestClient cliente;
    private final String url;

    public RedactorFlyerHttp(RestClient cliente, String baseUrl) {
        this.cliente = cliente;
        this.url = baseUrl.replaceAll("/+$", "") + "/agent/redactar-flyer";
    }

    @Override
    public Resultado redactar(Peticion p) {
        Cuerpo cuerpo = new Cuerpo(
                p.angulo().name(),
                new EventoJson(p.evento().nombre(), p.evento().info()),
                p.dias().stream().map(d -> new DiaJson(d.fecha().toString(), hora(d.inicio()), hora(d.fin()), d.sede()))
                        .toList(),
                new MarcaJson(p.marca().nombre()),
                p.ponente(),
                p.titularMaxPalabras(),
                p.anteriores().stream().map(t -> new TitularJson(t.titular(), t.titularAcento())).toList(),
                p.noSirve().stream().map(n -> new NoSirveJson(n.titular(), n.titularAcento(), n.motivo())).toList());
        try {
            Respuesta r = cliente.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo).retrieve().body(Respuesta.class);
            if (r == null) {
                return Resultado.noDisponible("respuesta vacía");
            }
            if (!r.disponible() || r.contenido() == null) {
                // Sin texto, pero con lo que gastaron sus intentos: se registra igual (FR-031).
                return new Resultado(false, r.motivo() == null || r.motivo().isBlank() ? "sin contenido" : r.motivo(),
                        null, null, false, null, uso(r.uso()), true);
            }
            ContenidoJson c = r.contenido();
            return new Resultado(true, null,
                    new Borrador(c.antetitulo(), c.titular(), c.titularAcento(), c.bajada(), c.pregunta(),
                            c.etiquetas(), c.puntos(), c.accion(), c.pie(), c.notaMargen()),
                    r.fotoIdeal(), Boolean.TRUE.equals(r.sinCaso()), r.titularSobra(), uso(r.uso()), true);
        } catch (RuntimeException e) {
            log.warn("redactar-flyer no disponible: {}", e.toString());
            // Sin conexión no hubo llamada ni gasto; un tiempo agotado o un error a medias, sí pudo gastar.
            return sinConexion(e) ? Resultado.sinLlamada("agente no disponible")
                    : Resultado.noDisponible("agente no disponible");
        }
    }

    private static Uso uso(UsoJson u) {
        return u == null ? null : new Uso(u.modelo(), u.tokensEntrada(), u.tokensEntradaCache(), u.tokensSalida());
    }

    /**
     * La petición no llegó al modelo: el agente no aceptó la conexión, o la rechazó con un 4xx (la
     * ruta no existe todavía o la petición no es válida), y entonces no llamó a nadie ni gastó nada.
     */
    private static boolean sinConexion(Throwable e) {
        if (e instanceof HttpClientErrorException) {
            return true;
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.ConnectException || t instanceof java.net.UnknownHostException
                    || t instanceof java.net.NoRouteToHostException) {
                return true;
            }
        }
        return false;
    }

    /** «17:00», como lo pide el contrato. */
    private static String hora(LocalTime hora) {
        return hora == null ? null : hora.toString().substring(0, 5);
    }

    // ---- el cuerpo y la respuesta, con los nombres del contrato

    record Cuerpo(String angulo, EventoJson evento, List<DiaJson> dias, MarcaJson marca, String ponente,
                  int titularMaxPalabras, List<TitularJson> anteriores, List<NoSirveJson> noSirve) {
    }

    record EventoJson(String nombre, List<String> info) {
    }

    record DiaJson(String fecha, String inicio, String fin, String sede) {
    }

    record MarcaJson(String nombre) {
    }

    record TitularJson(String titular, String titularAcento) {
    }

    record NoSirveJson(String titular, String titularAcento, String motivo) {
    }

    record Respuesta(boolean disponible, String motivo, ContenidoJson contenido, String fotoIdeal, Boolean sinCaso,
                     Integer titularSobra, UsoJson uso) {
    }

    record ContenidoJson(String antetitulo, String titular, String titularAcento, String bajada, String pregunta,
                         List<String> etiquetas, List<String> puntos, String accion, String pie, String notaMargen) {
    }

    record UsoJson(String modelo, Integer tokensEntrada, Integer tokensEntradaCache, Integer tokensSalida) {
    }
}
