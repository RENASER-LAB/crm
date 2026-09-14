package com.renaser.crm.renaser_crm.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Documentación navegable de la API.
 *
 * <ul>
 *   <li>{@code GET /openapi.yaml} — sirve <b>el contrato congelado</b>
 *       ({@code contracts/openapi-crm.yaml}) tal cual está en disco. A propósito <b>no</b> se
 *       genera desde el código: si el código se desvía del contrato, la página lo enseña en vez de
 *       taparlo. Es el mismo archivo del que P3 genera su cliente.</li>
 *   <li>{@code GET /docs} — interfaz de Scalar apuntando a ese YAML
 *       ({@code static/docs.html}).</li>
 * </ul>
 *
 * <p>Ruta configurable con {@code CONTRACTS_PATH} (por defecto {@code ./contracts}), igual que el
 * vault. Si el archivo no está, responde {@code 404} con un mensaje que dice dónde lo buscó.
 */
@RestController
@Configuration
public class DocumentacionController implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(DocumentacionController.class);
    private static final String CONTRATO = "openapi-crm.yaml";

    private final Path contrato;

    public DocumentacionController(@Value("${renaser.contratos.path:./contracts}") String raiz) {
        this.contrato = Path.of(raiz).resolve(CONTRATO);
    }

    @GetMapping(value = "/openapi.yaml", produces = "application/yaml;charset=UTF-8")
    public ResponseEntity<String> contrato() {
        if (!Files.isReadable(contrato)) {
            log.warn("No se puede leer el contrato en {}", contrato.toAbsolutePath());
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.TEXT_PLAIN)
                    .body("No se encontró " + CONTRATO + " en " + contrato.toAbsolutePath()
                            + ". Arranca desde la raíz del repo o define CONTRACTS_PATH.");
        }
        try {
            return ResponseEntity.ok(Files.readString(contrato, StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.error("Fallo leyendo el contrato {}", contrato.toAbsolutePath(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.TEXT_PLAIN)
                    .body("No se pudo leer el contrato");
        }
    }

    /** {@code /docs} sin barra final sirve la página de Scalar. */
    @Override
    public void addViewControllers(ViewControllerRegistry registro) {
        registro.addViewController("/docs").setViewName("forward:/docs.html");
        registro.addViewController("/docs/").setViewName("forward:/docs.html");
    }
}
