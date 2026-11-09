package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Los dominios propios de las landings del generador, como el dominio conectado de Systeme.io: cada landing con
 * «Ruta URL» se abre también en {@code https://<su dominio>/<ruta>} (deploy/landings-subdominio.md).
 *
 * <p>Caddy manda esos dominios al CRM: {@code /l/*} tal cual y todo lo demás reescrito a {@code /l/ruta/<…>}, que
 * atiende {@code LandingPublicaController}. Sin dominio configurado la ruta se puede guardar igual: queda lista para
 * cuando el DNS apunte aquí, y mientras tanto la landing sigue en {@code /l/<código>/}.
 *
 * <p>{@code renaser.campanas.dominio-landings}: el dominio principal, sin {@code https://}
 * ({@code eventos.escuelarenaser.com}); es el de las landings que no eligieron otro.
 * {@code renaser.campanas.raiz-landings}: adónde lleva su raíz ({@code https://www.escuelarenaser.com}); vacío, a «Esta
 * página no existe». {@code renaser.campanas.otros-dominios-landings}: los demás, separados por comas
 * ({@code renaser.pe, eventos.paraisorenaser.com}). {@code renaser.campanas.raices-landings}: la raíz de cada uno de
 * esos, como {@code dominio=url} separados por comas; el que no aparece, a «Esta página no existe».
 *
 * <p>Cada landing elige su dominio y solo se abre en ese: la misma ruta puede repetirse en dominios distintos.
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
    private final List<String> dominios;
    private final Map<String, String> raices;

    public DominioLandings(@Value("${renaser.campanas.dominio-landings:}") String dominio,
                           @Value("${renaser.campanas.raiz-landings:}") String raiz,
                           @Value("${renaser.campanas.otros-dominios-landings:}") String otros,
                           @Value("${renaser.campanas.raices-landings:}") String raices) {
        this.dominio = limpiarDominio(dominio);
        this.raiz = raiz == null || raiz.isBlank() ? null : raiz.trim();
        LinkedHashSet<String> todos = new LinkedHashSet<>();
        if (this.dominio != null) {
            todos.add(this.dominio);
        }
        for (String otro : lista(otros)) {
            String d = limpiarDominio(otro);
            if (d != null) {
                todos.add(d);
            }
        }
        this.dominios = List.copyOf(todos);
        Map<String, String> mapa = new HashMap<>();
        for (String par : lista(raices)) {
            int igual = par.indexOf('=');
            String d = igual < 0 ? null : limpiarDominio(par.substring(0, igual));
            String url = igual < 0 ? "" : par.substring(igual + 1).trim();
            if (d != null && !url.isEmpty()) {
                mapa.put(d, url);
            }
        }
        if (this.dominio != null && this.raiz != null) {
            mapa.put(this.dominio, this.raiz);
        }
        this.raices = Map.copyOf(mapa);
    }

    private static List<String> lista(String valor) {
        return valor == null ? List.of()
                : Arrays.stream(valor.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    /** {@code https://Eventos.Renaser.pe/} → {@code eventos.renaser.pe}; vacío → {@code null}. */
    public static String limpiarDominio(String escrito) {
        if (escrito == null) {
            return null;
        }
        String d = escrito.trim().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceAll("/+$", "");
        return d.isEmpty() ? null : d;
    }

    /** El dominio principal: el de las landings que no eligieron otro. */
    public Optional<String> dominio() {
        return Optional.ofNullable(dominio);
    }

    /** Todos los dominios configurados, el principal primero: los que se pueden elegir en la consola. */
    public List<String> dominios() {
        return dominios;
    }

    /** Adónde lleva la raíz de ese dominio, si se configuró. */
    public Optional<String> raiz(String host) {
        String d = limpiarDominio(host);
        return d == null ? Optional.empty() : Optional.ofNullable(raices.get(d));
    }

    /** El pedido llegó por uno de los dominios de las landings (Caddy pasa el Host tal cual). */
    public boolean esUnDominio(String host) {
        String d = limpiarDominio(host);
        return d != null && dominios.contains(d);
    }

    /** El dominio de una landing: el que eligió o, si no eligió, el principal. {@code null} si no hay ninguno. */
    public String deLaLanding(String guardado) {
        return guardado != null ? guardado : dominio;
    }

    /**
     * El dominio pedido desde la consola, ya limpio: vacío → el principal ({@code null} si no hay). 422 si no es uno
     * de los configurados.
     */
    public String elegir(String pedido) {
        String d = limpiarDominio(pedido);
        if (d == null) {
            return dominio;
        }
        if (!dominios.contains(d)) {
            throw new DatoInvalidoException("El dominio «" + d + "» no está conectado a las landings");
        }
        return d;
    }

    /**
     * {@code https://<dominio>/<ruta>}: el link de los anuncios. {@code null} sin ruta o si su dominio no está
     * conectado.
     */
    public String enlace(String dominioGuardado, String rutaUrl) {
        String d = deLaLanding(dominioGuardado);
        return d == null || rutaUrl == null || !dominios.contains(d) ? null : "https://" + d + "/" + rutaUrl;
    }

    /** Su dominio si está conectado, para mostrar la ruta entera; {@code null} si no. */
    public String conectado(String dominioGuardado) {
        String d = deLaLanding(dominioGuardado);
        return d != null && dominios.contains(d) ? d : null;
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
