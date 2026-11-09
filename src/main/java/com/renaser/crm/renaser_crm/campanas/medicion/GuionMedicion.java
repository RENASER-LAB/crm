package com.renaser.crm.renaser_crm.campanas.medicion;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code /l/<código>/medicion.js} (specs/025): el guion {@code campanas/medicion.js} con la configuración vigente de
 * la landing (Pixel, prefijo, etapas y versión). Solo lleva lo que de todos modos es público en la página: nunca el
 * token de Meta ni datos de la persona. Sin medición (o una landing archivada o inexistente), un guion que no hace
 * nada.
 */
@Component
public class GuionMedicion {

    static final String RECURSO = "campanas/medicion.js";
    static final String HUECO = "/*CONFIG*/null";
    /** Lo que se sirve cuando no hay nada que medir: no rompe la página ni pide nada. */
    public static final String VACIO = "/* Renaser: esta landing no tiene medición configurada. */\n";

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final String plantilla;
    private final String base;

    public GuionMedicion(CampanasProperties propiedades) {
        this.plantilla = leer();
        this.base = propiedades.apiBase() == null ? "" : propiedades.apiBase().replaceAll("/+$", "");
    }

    public String guion(Optional<MedicionVariantes.ParaGuion> config) {
        return config.map(this::conConfig).orElse(VACIO);
    }

    String conConfig(MedicionVariantes.ParaGuion c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codigo", c.codigo());
        m.put("v", c.version());
        m.put("rev", c.revision());
        m.put("base", base);
        m.put("pixel", c.pixel());
        m.put("agregar", c.agregar());
        m.put("pixelesHtml", c.pixelesHtml());
        m.put("prefijo", c.prefijo());
        m.put("etapas", c.etapas().stream().map(e -> {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("e", EtapasMeta.evento(c.prefijo(), e.nombre()));
            x.put("n", e.nombre());
            x.put("o", e.orden());
            x.put("d", e.disparador());
            return x;
        }).toList());
        m.put("formulario", c.formulario());
        // Dentro de un <script> un «</» cerraría el bloque; en una cadena JSON «<\/» es lo mismo.
        String json = JSON.writeValueAsString(m).replace("</", "<\\/")
                .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
        return plantilla.replace(HUECO, json);
    }

    private static String leer() {
        try (InputStream in = new ClassPathResource(RECURSO).getInputStream()) {
            String texto = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (!texto.contains(HUECO)) {
                throw new IllegalStateException(RECURSO + " no tiene el hueco de la configuración");
            }
            return texto;
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + RECURSO, e);
        }
    }
}
