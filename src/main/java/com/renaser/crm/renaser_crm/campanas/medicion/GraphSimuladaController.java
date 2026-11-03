package com.renaser.crm.renaser_crm.campanas.medicion;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Una Graph API simulada para dev y para las E2E (specs/025): {@code renaser.meta-anuncios.simulada=true} y
 * {@code base-url} apuntando a {@code /dev/meta-graph} del propio CRM. Nunca existe en producción.
 *
 * <ul>
 *   <li>{@code GET /dev/meta-graph/{versión}/me/adaccounts}, {@code /{cuenta}/adspixels} y {@code /{pixel}/stats}
 *       responden como Meta: los Pixel de la marca y los que se programen, con sus conteos por hora;</li>
 *   <li>con el token equivocado responde el error 190; un Pixel que la cuenta no ve, el 10;</li>
 *   <li>{@code PUT /dev/meta-graph/simulacion/{pixel}} programa un Pixel: nombre, conteos por hora y un error
 *       (190, 10 o 500); {@code GET} dice cuántas veces se leyó; {@code DELETE} lo olvida.</li>
 * </ul>
 */
@RestController
@RequestMapping("/dev/meta-graph")
@ConditionalOnProperty(name = "renaser.meta-anuncios.simulada", havingValue = "true")
public class GraphSimuladaController {

    static final String CUENTA = "act_1486541799973971";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")
            .withZone(ZoneOffset.UTC);

    /** Un Pixel simulado. {@code error}: 190, 10, 500 o {@code null}. */
    public record Simulacion(String nombre, Integer error, List<Conteo> conteos) {
    }

    public record Conteo(String evento, Instant hora, long conteo) {
    }

    private record Estado(Simulacion simulacion, AtomicInteger lecturas) {
    }

    private final MetaAnunciosProperties propiedades;
    private final Map<String, Estado> pixeles = new ConcurrentHashMap<>();

    public GraphSimuladaController(MetaAnunciosProperties propiedades) {
        this.propiedades = propiedades;
        pixeles.put("778440021931735", new Estado(new Simulacion("Pixel de Alto Rendimiento", null, List.of()),
                new AtomicInteger()));
        pixeles.put("1556298582507183", new Estado(new Simulacion("Pixel de Alquimia y Experience", null, List.of()),
                new AtomicInteger()));
    }

    // ------------------------------------------------------------------ control

    @PutMapping("/simulacion/{pixel}")
    public Map<String, Object> programar(@PathVariable String pixel, @RequestBody Simulacion s) {
        Estado antes = pixeles.get(pixel);
        pixeles.put(pixel, new Estado(new Simulacion(s.nombre(), s.error(), s.conteos() == null ? List.of() : s.conteos()),
                antes == null ? new AtomicInteger() : antes.lecturas()));
        return estado(pixel);
    }

    @GetMapping("/simulacion/{pixel}")
    public Map<String, Object> estado(@PathVariable String pixel) {
        Estado e = pixeles.get(pixel);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("pixel", pixel);
        r.put("programado", e != null);
        r.put("lecturas", e == null ? 0 : e.lecturas().get());
        return r;
    }

    @DeleteMapping("/simulacion/{pixel}")
    public ResponseEntity<Void> olvidar(@PathVariable String pixel) {
        pixeles.remove(pixel);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------ como Meta

    @GetMapping("/{version}/me/adaccounts")
    public ResponseEntity<Map<String, Object>> cuentas(@RequestHeader(value = "Authorization", required = false) String auth) {
        if (!autorizado(auth)) {
            return error(190);
        }
        return ResponseEntity.ok(Map.of("data", List.of(Map.of("id", CUENTA, "name", "Renaser Lab"))));
    }

    @GetMapping("/{version}/{cuenta}/adspixels")
    public ResponseEntity<Map<String, Object>> pixelesDeCuenta(@PathVariable String cuenta,
                                                              @RequestHeader(value = "Authorization", required = false) String auth) {
        if (!autorizado(auth)) {
            return error(190);
        }
        if (!CUENTA.equals(cuenta)) {
            return error(10);
        }
        List<Map<String, Object>> data = new ArrayList<>();
        new TreeMap<>(pixeles).forEach((id, e) -> {
            if (e.simulacion().error() == null || e.simulacion().error() != 10) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("id", id);
                p.put("name", e.simulacion().nombre() == null ? "Pixel " + id : e.simulacion().nombre());
                data.add(p);
            }
        });
        return ResponseEntity.ok(Map.of("data", data));
    }

    @GetMapping("/{version}/{pixel}/stats")
    public ResponseEntity<Map<String, Object>> stats(@PathVariable String pixel,
                                                     @RequestParam(value = "start_time", required = false) Long desde,
                                                     @RequestParam(value = "end_time", required = false) Long hasta,
                                                     @RequestHeader(value = "Authorization", required = false) String auth) {
        if (!autorizado(auth)) {
            return error(190);
        }
        Estado e = pixeles.get(pixel);
        if (e == null) {
            return error(10);
        }
        e.lecturas().incrementAndGet();
        if (e.simulacion().error() != null) {
            return error(e.simulacion().error());
        }
        Map<Instant, List<Map<String, Object>>> porHora = new TreeMap<>();
        for (Conteo c : e.simulacion().conteos()) {
            Instant hora = c.hora().truncatedTo(ChronoUnit.HOURS);
            if ((desde != null && hora.getEpochSecond() < desde - 3600) || (hasta != null && hora.getEpochSecond() > hasta)) {
                continue;
            }
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("value", c.evento());
            x.put("count", c.conteo());
            porHora.computeIfAbsent(hora, h -> new ArrayList<>()).add(x);
        }
        List<Map<String, Object>> data = new ArrayList<>();
        porHora.forEach((hora, eventos) -> {
            Map<String, Object> bloque = new LinkedHashMap<>();
            bloque.put("aggregation", "event");
            bloque.put("start_time", FECHA.format(hora));
            bloque.put("data", eventos);
            data.add(bloque);
        });
        return ResponseEntity.ok(Map.of("data", data));
    }

    private boolean autorizado(String auth) {
        return propiedades.tieneToken() && ("Bearer " + propiedades.token()).equals(auth);
    }

    private static ResponseEntity<Map<String, Object>> error(int codigo) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("message", switch (codigo) {
            case 190 -> "Error validating access token (simulado)";
            case 10 -> "(#10) Application does not have permission for this action (simulado)";
            default -> "An unexpected error has occurred (simulado)";
        });
        e.put("type", codigo == 190 ? "OAuthException" : "FacebookApiException");
        e.put("code", codigo);
        e.put("fbtrace_id", "simulado");
        HttpStatus estado = codigo == 190 ? HttpStatus.UNAUTHORIZED : codigo == 10 ? HttpStatus.FORBIDDEN
                : HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(estado).body(Map.of("error", e));
    }
}
