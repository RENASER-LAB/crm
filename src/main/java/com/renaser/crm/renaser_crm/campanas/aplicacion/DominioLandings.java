package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * El subdominio propio de las landings del generador, como el dominio conectado de Systeme.io: cada landing con
 * «Ruta URL» se abre también en {@code https://<dominio>/<ruta>} (deploy/landings-subdominio.md).
 *
 * <p>Caddy manda ese subdominio al CRM: {@code /l/*} tal cual y todo lo demás reescrito a {@code /l/ruta/<…>}, que
 * atiende {@code LandingPublicaController}. Sin dominio configurado la ruta se puede guardar igual: queda lista para
 * cuando el DNS apunte aquí, y mientras tanto la landing sigue en {@code /l/<código>/}.
 *
 * <p>{@code renaser.campanas.dominio-landings}: el subdominio, sin {@code https://} ({@code eventos.escuelarenaser.com}).
 * {@code renaser.campanas.raiz-landings}: adónde lleva su raíz ({@code https://www.escuelarenaser.com}); vacío, a «Esta
 * página no existe».
 */
@Component
public class DominioLandings {

    public static final int RUTA_MIN = 2;
    public static final int RUTA_MAX = 80;
    private static final Pattern RUTA = Pattern.compile("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?");
    /** {@code /l/*} va directo al CRM en el subdominio; {@code api} queda libre por si el registro pasa por ahí. */
    private static final Set<String> RESERVADAS = Set.of("l", "api");

    private final String dominio;
    private final String raiz;

    public DominioLandings(@Value("${renaser.campanas.dominio-landings:}") String dominio,
                           @Value("${renaser.campanas.raiz-landings:}") String raiz) {
        this.dominio = limpiarDominio(dominio);
        this.raiz = raiz == null || raiz.isBlank() ? null : raiz.trim();
    }

    /** {@code https://Eventos.Renaser.pe/} → {@code eventos.renaser.pe}; vacío → {@code null}. */
    public static String limpiarDominio(String escrito) {
        if (escrito == null) {
            return null;
        }
        String d = escrito.trim().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceAll("/+$", "");
        return d.isEmpty() ? null : d;
    }

    public Optional<String> dominio() {
        return Optional.ofNullable(dominio);
    }

    /** Adónde lleva la raíz del subdominio, si se configuró. */
    public Optional<String> raiz() {
        return Optional.ofNullable(raiz);
    }

    /** El pedido llegó por el subdominio de las landings (Caddy pasa el Host tal cual). */
    public boolean esElDominio(String host) {
        return dominio != null && host != null && dominio.equalsIgnoreCase(host);
    }

    /** {@code https://<dominio>/<ruta>}: el link de los anuncios. {@code null} sin dominio o sin ruta. */
    public String enlace(String rutaUrl) {
        return dominio == null || rutaUrl == null ? null : "https://" + dominio + "/" + rutaUrl;
    }

    /** Una ruta ya guardada: lo que se busca en la base al servirla. */
    public static boolean rutaValida(String ruta) {
        return ruta != null && ruta.length() >= RUTA_MIN && ruta.length() <= RUTA_MAX && RUTA.matcher(ruta).matches()
                && !RESERVADAS.contains(ruta);
    }

    /**
     * «Sistema de Alto Rendimiento» → {@code sistema-de-alto-rendimiento}: sin tildes, en minúsculas y con un guion
     * donde había espacios u otros signos. Vacía → {@code null} (sin ruta propia). 422 si no queda una ruta usable.
     */
    public static String normalizar(String escrita) {
        if (escrita == null || escrita.isBlank()) {
            return null;
        }
        String ruta = Normalizer.normalize(escrita.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (ruta.length() < RUTA_MIN || ruta.length() > RUTA_MAX) {
            throw new DatoInvalidoException("La ruta tiene que tener entre " + RUTA_MIN + " y " + RUTA_MAX
                    + " letras, números o guiones");
        }
        if (RESERVADAS.contains(ruta)) {
            throw new DatoInvalidoException("La ruta «" + ruta + "» está reservada: elige otra");
        }
        return ruta;
    }
}
