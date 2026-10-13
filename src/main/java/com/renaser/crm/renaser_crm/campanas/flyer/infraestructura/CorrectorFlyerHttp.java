package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import java.time.LocalTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * {@code POST /agent/corregir-flyer} en agent-service ({@code contracts/openapi-agent.yaml}, T063).
 * Igual que {@link RedactorFlyerHttp}: cualquier fallo —tiempo agotado, agente caído, respuesta vacía
 * o rota— es «no disponible», nunca una excepción.
 */
public class CorrectorFlyerHttp implements CorrectorFlyer {

    private static final Logger log = LoggerFactory.getLogger(CorrectorFlyerHttp.class);

    private final RestClient cliente;
    private final String url;

    public CorrectorFlyerHttp(RestClient cliente, String baseUrl) {
        this.cliente = cliente;
        this.url = baseUrl.replaceAll("/+$", "") + "/agent/corregir-flyer";
    }

    @Override
    public Resultado corregir(Peticion p) {
        ContenidoFlyer c = p.contenido();
        Cuerpo cuerpo = new Cuerpo(
                p.angulo().name(),
                new ContenidoJson(c.antetitulo(), c.titular(), c.titularAcento(), c.bajada(), c.pregunta(),
                        c.etiquetas(), c.puntos(), c.accion(), c.pie(), c.notaMargen()),
                p.fotoIdeal(),
                p.instruccion(),
                new EventoJson(p.evento().nombre(), p.evento().info()),
                p.dias().stream().map(d -> new DiaJson(d.fecha().toString(), hora(d.inicio()), hora(d.fin()), d.sede()))
                        .toList(),
                new MarcaJson(p.marca().nombre()),
                p.ponente(),
                p.titularMaxPalabras());
        try {
            Respuesta r = cliente.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo).retrieve().body(Respuesta.class);
            if (r == null) {
                return Resultado.noDisponible("respuesta vacía");
            }
            Tipo tipo = tipo(r.tipo());
            if (!r.disponible() || tipo == null || (tipo == Tipo.CAMBIO && r.contenido() == null)) {
                // Sin respuesta, pero con lo que gastaron sus intentos: se registra igual (FR-031).
                return new Resultado(false, r.motivo() == null || r.motivo().isBlank() ? "sin respuesta" : r.motivo(),
                        null, null, null, null, null, uso(r.uso()), true);
            }
            ContenidoJson n = tipo == Tipo.CAMBIO ? r.contenido() : null;
            RedactorFlyer.Borrador borrador = n == null ? null
                    : new RedactorFlyer.Borrador(n.antetitulo(), n.titular(), n.titularAcento(), n.bajada(), n.pregunta(),
                            n.etiquetas(), n.puntos(), n.accion(), n.pie(), n.notaMargen());
            return new Resultado(true, null, tipo, r.respuesta(), borrador, r.fotoIdeal(), r.titularSobra(),
                    uso(r.uso()), true);
        } catch (RuntimeException e) {
            log.warn("corregir-flyer no disponible: {}", e.toString());
            // Sin conexión no hubo llamada ni gasto; un tiempo agotado o un error a medias, sí pudo gastar.
            return sinConexion(e) ? Resultado.sinLlamada("agente no disponible")
                    : Resultado.noDisponible("agente no disponible");
        }
    }

    private static Tipo tipo(String tipo) {
        if (tipo == null) {
            return null;
        }
        try {
            return Tipo.valueOf(tipo);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static RedactorFlyer.Uso uso(UsoJson u) {
        return u == null ? null
                : new RedactorFlyer.Uso(u.modelo(), u.tokensEntrada(), u.tokensEntradaCache(), u.tokensSalida());
    }

    /** Como en {@link RedactorFlyerHttp}: sin conexión, o un 4xx, la petición no llegó al modelo. */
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

    record Cuerpo(String angulo, ContenidoJson contenido, String fotoIdeal, String instruccion, EventoJson evento,
                  List<DiaJson> dias, MarcaJson marca, String ponente, int titularMaxPalabras) {
    }

    record ContenidoJson(String antetitulo, String titular, String titularAcento, String bajada, String pregunta,
                         List<String> etiquetas, List<String> puntos, String accion, String pie, String notaMargen) {
    }

    record EventoJson(String nombre, List<String> info) {
    }

    record DiaJson(String fecha, String inicio, String fin, String sede) {
    }

    record MarcaJson(String nombre) {
    }

    record Respuesta(boolean disponible, String motivo, String tipo, String respuesta, ContenidoJson contenido,
                     String fotoIdeal, Integer titularSobra, UsoJson uso) {
    }

    record UsoJson(String modelo, Integer tokensEntrada, Integer tokensEntradaCache, Integer tokensSalida) {
    }
}
