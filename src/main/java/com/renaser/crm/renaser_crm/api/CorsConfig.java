package com.renaser.crm.renaser_crm.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Permite que la landing llame a {@code /api} desde otro dominio.
 *
 * <p>Hace falta en cuanto la landing deja de vivir junto al CRM. Subida a Systeme.io, el
 * {@code POST /api/intake} es una petición de origen cruzado: el navegador manda antes un
 * {@code OPTIONS} y, si la respuesta no trae {@code Access-Control-Allow-Origin}, <b>bloquea el
 * envío</b>. El formulario parece funcionar, nadie queda registrado y no sale ningún correo.
 *
 * <p>Se configura con {@code CORS_ORIGENES}, una lista separada por comas. <b>Vacía, CORS queda
 * apagado</b> y todo se comporta como antes, que es lo correcto cuando la landing se sirve desde
 * el propio CRM.
 *
 * <pre>
 * CORS_ORIGENES=https://renaser.systeme.io,https://www.renaser.pe
 * </pre>
 *
 * <p><b>Esto no es una medida de seguridad.</b> CORS sólo le dice al navegador qué páginas pueden
 * leer la respuesta; cualquiera puede llamar al endpoint con {@code curl} desde donde quiera, con
 * o sin esta lista. Lo que protege el registro es el consentimiento obligatorio, la idempotencia
 * por teléfono y el cierre por fecha, no esta configuración.
 *
 * <p>Los dominios propios de las landings ({@code renaser.campanas.dominio-landings} y
 * {@code otros-dominios-landings}, deploy/landings-subdominio.md) se suman solos: las páginas viven ahí y registran
 * en {@code https://<dominio del CRM>/api/intake}. Si la lista estaba vacía, se suma también el origen del propio CRM ({@code renaser.campanas.api-base}): con CORS encendido, la
 * consola manda {@code Origin} y detrás de Caddy Spring la toma por otro origen (ver {@code CorsConsolaIT}).
 *
 * <p>Sólo cubre {@code /api}. {@code /webhooks/whatsapp} queda fuera a propósito: ahí no entra un
 * navegador sino Meta, y lo que lo protege es la firma {@code X-Hub-Signature-256}.
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CorsConfig.class);

    private final List<String> origenes;

    public CorsConfig(@Value("${renaser.cors.origenes:}") String configurados,
                      @Value("${renaser.campanas.dominio-landings:}") String dominioLandings,
                      @Value("${renaser.campanas.otros-dominios-landings:}") String otrosDominios,
                      @Value("${renaser.campanas.api-base:}") String apiBase) {
        List<String> lista = new ArrayList<>(Arrays.stream(configurados.split(","))
                .map(String::trim)
                .filter(o -> !o.isEmpty())
                .toList());
        List<String> landings = new ArrayList<>();
        landings.add(dominioLandings);
        landings.addAll(Arrays.asList(otrosDominios.split(",")));
        for (String dominio : landings) {
            String o = origen(dominio);
            if (o != null && !lista.contains("*") && !lista.contains(o)) {
                String crm = origen(apiBase);
                if (lista.isEmpty() && crm != null) {
                    lista.add(crm);
                }
                lista.add(o);
            }
        }
        this.origenes = List.copyOf(lista);
    }

    /** {@code eventos.renaser.pe} o {@code https://eventos.renaser.pe/} → {@code https://eventos.renaser.pe}. */
    private static String origen(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String o = valor.trim().toLowerCase(Locale.ROOT).replaceAll("/+$", "");
        return o.startsWith("http://") || o.startsWith("https://") ? o : "https://" + o;
    }

    @Override
    public void addCorsMappings(CorsRegistry registro) {
        if (origenes.isEmpty()) {
            log.info("cors.apagado: la landing tiene que servirse desde este mismo origen");
            return;
        }
        log.info("cors.activo origenes={}", origenes);
        registro.addMapping("/api/**")
                .allowedOrigins(origenes.toArray(String[]::new))
                // POST para el registro. PUT y DELETE para la consola: detras de Caddy la app ve su
                // propio host (app:8080) y el navegador manda Origin https://crm..., asi que para
                // Spring la consola es "otro origen". Sin PUT aqui, Guardar un evento respondia 403
                // sin dejar nada en el log (23 sep). Authorization es la clave del login de la consola.
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("Content-Type", "Authorization")
                // Sin credenciales: no hay cookies ni sesión, y activarlas impediría usar varios
                // orígenes con comodín si algún día se necesita.
                .allowCredentials(false)
                .maxAge(3600);
    }
}
