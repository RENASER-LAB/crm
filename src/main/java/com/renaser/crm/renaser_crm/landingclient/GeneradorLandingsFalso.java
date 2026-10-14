package com.renaser.crm.renaser_crm.landingclient;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.util.HtmlUtils;

/**
 * El generador de landings de mentira, para {@code dev} y las pruebas (constitución VI): sin IA ni red. Arma
 * al instante una landing mínima con los datos del pedido (nombre, quién dirige, fechas y lugar, formulario
 * con su selector de fechas) y la sube como versión nueva de su landing, así que la revisión y la aprobación
 * de siempre se pueden probar de punta a punta.
 */
public class GeneradorLandingsFalso implements GeneradorLandings {

    /** Cómo se sube un HTML a una landing del CRM (en la práctica, {@code GestionVariantes.subirVersion}). */
    @FunctionalInterface
    public interface Subida {
        void subir(UUID varianteId, String nombreArchivo, byte[] html);
    }

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM",
            Locale.forLanguageTag("es-PE"));

    private final Subida subida;
    private final Map<String, Pedido> pedidos = new ConcurrentHashMap<>();

    public GeneradorLandingsFalso(Subida subida) {
        this.subida = subida;
    }

    @Override
    public Trabajo crear(Pedido pedido) {
        String id = "falso-" + UUID.randomUUID();
        pedidos.put(id, pedido);
        return new Trabajo(id, "falso-" + pedido.varianteId());
    }

    @Override
    public Avance avance(String trabajoId) {
        if (!pedidos.containsKey(trabajoId)) {
            throw new Rechazado("Ese trabajo no existe en el generador.");
        }
        return new Avance("listo", "Listo", true, false, null);
    }

    @Override
    public void publicar(Trabajo trabajo) {
        Pedido p = pedidos.remove(trabajo.trabajoId());
        if (p == null) {
            throw new Rechazado("Ese trabajo no existe en el generador.");
        }
        subida.subir(p.varianteId(), "landing-ia.html", html(p).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public long esperaEntreConsultasMs() {
        return 0;
    }

    /**
     * La landing mínima. Con una sola fecha no lleva selector (la persona se inscribe en el día de la campaña);
     * con varias, una opción por fecha, como lo espera la revisión del CRM.
     */
    static String html(Pedido p) {
        StringBuilder opciones = new StringBuilder();
        StringBuilder fechas = new StringBuilder();
        for (Sesion s : p.sesiones()) {
            String dia = FECHA.format(s.fecha());
            String texto = dia + " · " + s.inicio();
            opciones.append("<option>").append(e(texto)).append("</option>");
            fechas.append("<li>").append(e(texto)).append(" — ").append(e(s.lugar()))
                    .append(s.ciudad() == null ? "" : ", " + e(s.ciudad())).append("</li>");
        }
        return "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" "
                + "content=\"width=device-width, initial-scale=1\"><title>" + e(p.evento()) + "</title></head><body>"
                + "<h1>" + e(p.evento()) + "</h1>"
                + (p.quienDirige() == null ? "" : "<p>Con " + e(p.quienDirige()) + "</p>")
                + "<ul>" + fechas + "</ul>"
                + "<section id=\"registro\"><form><input id=\"fullname\"><input id=\"email\"><input id=\"phone\">"
                + (p.sesiones().size() > 1
                        ? "<select id=\"session\"><option>Selecciona una fecha</option>" + opciones + "</select>" : "")
                + "<button>Quiero mi entrada</button></form></section></body></html>";
    }

    private static String e(String texto) {
        return texto == null ? "" : HtmlUtils.htmlEscape(texto);
    }
}
