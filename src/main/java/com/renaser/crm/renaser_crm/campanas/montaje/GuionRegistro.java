package com.renaser.crm.renaser_crm.campanas.montaje;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * El guion de registro ({@code registro.js}) y sus estilos, tal como los compila
 * {@code npm run landing:guion} desde {@code crm-ui/src/landing/registro.ts}.
 *
 * <p>Se leen del classpath {@code static/landing/} porque es donde el build de Angular los deja
 * dentro del jar: el backend incrusta exactamente el mismo guion que la consola sirve, sin copiarlo
 * a mano ni pedirlo por red. Van <b>en línea</b> dentro del HTML final para que el archivo sea
 * autónomo: se sube a cualquier alojamiento sin depender de que el CRM sirva nada.
 *
 * <p>Se lee una vez y se guarda: el jar no cambia mientras corre, y así el HTML final depende de
 * un solo valor fijo (reproducible byte a byte). Si falta, no se guarda el hueco: basta con volver
 * a desplegar con el guion para que aparezca sin reiniciar la caché.
 *
 * <p>En local ({@code renaser.campanas.guion-dir}, solo el perfil dev), si el jar se construyó sin la consola el guion
 * se lee de esa carpeta ({@code crm-ui/public/landing}, la que deja {@code npm run landing:guion}).
 */
@Component
public class GuionRegistro {

    private static final Logger log = LoggerFactory.getLogger(GuionRegistro.class);
    static final String JS = "static/landing/registro.js";
    static final String CSS = "static/landing/registro.css";

    /** El guion minificado y su hoja de estilos. */
    public record Guion(String js, String css) {
    }

    private volatile Guion cargado;
    private final String carpeta;

    public GuionRegistro() {
        this("");
    }

    @Autowired
    public GuionRegistro(@Value("${renaser.campanas.guion-dir:}") String carpeta) {
        this.carpeta = carpeta == null ? "" : carpeta.strip();
    }

    public Optional<Guion> guion() {
        Guion g = cargado;
        if (g != null) {
            return Optional.of(g);
        }
        Optional<String> js = leer(JS).or(() -> deCarpeta("registro.js"));
        Optional<String> css = leer(CSS).or(() -> deCarpeta("registro.css"));
        if (js.isEmpty() || css.isEmpty()) {
            log.warn("Falta {} o {} en el classpath: ejecuta `npm --prefix crm-ui run landing:guion` antes del build",
                    JS, CSS);
            return Optional.empty();
        }
        cargado = new Guion(js.get(), css.get());
        return Optional.of(cargado);
    }

    private Optional<String> deCarpeta(String archivo) {
        if (carpeta.isEmpty()) {
            return Optional.empty();
        }
        Path ruta = Path.of(carpeta, archivo);
        try {
            return Files.isRegularFile(ruta) ? Optional.of(Files.readString(ruta, StandardCharsets.UTF_8)) : Optional.empty();
        } catch (IOException e) {
            log.warn("No se pudo leer {}: {}", ruta, e.toString());
            return Optional.empty();
        }
    }

    private static Optional<String> leer(String ruta) {
        ClassPathResource recurso = new ClassPathResource(ruta);
        if (!recurso.exists()) {
            return Optional.empty();
        }
        try (InputStream in = recurso.getInputStream()) {
            return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("No se pudo leer {}: {}", ruta, e.toString());
            return Optional.empty();
        }
    }
}
