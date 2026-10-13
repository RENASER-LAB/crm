package com.renaser.crm.renaser_crm.api;

import java.io.IOException;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Hace que las rutas de la consola de Angular ({@code /entrada}, {@code /escaner},
 * {@code /asistentes}…) devuelvan el {@code index.html} en vez de un {@code 404}.
 *
 * <p>Hace falta en cuanto la aplicación sirve el front y la API desde el mismo origen, que es la
 * forma de desplegar esto sin configurar CORS. El router de Angular vive en el navegador: el
 * servidor sólo tiene que entregar el {@code index.html} y dejar que el front resuelva la ruta.
 *
 * <p><b>Lo que más importa aquí:</b> el enlace del correo es {@code /entrada#<pase>}. Sin este
 * reenvío, quien lo abre recibe un 404 y se queda sin su entrada.
 *
 * <p>No toca {@code /api}, {@code /webhooks}, {@code /actuator}, {@code /docs} ni {@code /dev}:
 * esas las resuelven sus controllers antes de llegar al manejador de estáticos. Y un fichero que
 * existe de verdad —{@code /inscribirse/…html}, un {@code .js}, una fuente— se sirve tal cual;
 * sólo cae al {@code index.html} lo que no existe en disco.
 */
@Component
public class SpaFallbackConfig implements WebMvcConfigurer {

    /**
     * Espacios que nunca caen al {@code index.html}.
     *
     * <p>Sin esto, un {@code GET /api/lo-que-sea} inexistente devuelve {@code 200} con una página
     * HTML en vez de {@code 404}: el cliente generado de P3 intentaría parsear eso como JSON y el
     * error real quedaría enterrado. Un endpoint que no existe tiene que decir que no existe.
     */
    private static final List<String> NO_SON_DEL_FRONT =
            List.of("api/", "webhooks/", "actuator/", "dev/", "docs", "openapi.yaml",
                    // Landings publicadas (specs/010): nunca caen en la consola.
                    "l/");

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registro) {
        registro.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String ruta, Resource ubicacion)
                            throws IOException {
                        Resource pedido = ubicacion.createRelative(ruta);
                        if (pedido.exists() && pedido.isReadable()) {
                            return pedido;
                        }
                        // Una ruta con extensión que no existe es un fichero que falta, no una
                        // ruta de Angular: devolver el index.html ahí enmascara despliegues rotos
                        // y hace que un .js ausente llegue al navegador como HTML.
                        if (tieneExtension(ruta) || esDelBackend(ruta)) {
                            return null;
                        }
                        Resource index = ubicacion.createRelative("index.html");
                        return index.exists() ? index : null;
                    }
                });
    }

    private static boolean tieneExtension(String ruta) {
        int barra = ruta.lastIndexOf('/');
        return ruta.indexOf('.', barra + 1) >= 0;
    }

    /** La ruta llega aquí sin la barra inicial, así que los prefijos se comparan sin ella. */
    private static boolean esDelBackend(String ruta) {
        String limpia = ruta.startsWith("/") ? ruta.substring(1) : ruta;
        return NO_SON_DEL_FRONT.stream().anyMatch(limpia::startsWith);
    }
}
