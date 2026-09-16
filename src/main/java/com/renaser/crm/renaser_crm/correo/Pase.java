package com.renaser.crm.renaser_crm.correo;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

/**
 * Codifica el pase que viaja en {@code /entrada#<pase>}.
 *
 * <p>Espejo exacto de {@code crm-ui/src/app/core/qr/pase.ts}, que es quien lo <b>decodifica</b>.
 * Si estos dos dejan de coincidir, el enlace del correo abre una entrada en blanco, así que hay
 * una prueba que fija el formato byte a byte.
 *
 * <p>Va en el fragmento y no en la query por lo que explica el archivo de TypeScript: el
 * navegador nunca manda el fragmento al servidor, y el token es una credencial al portador.
 *
 * <p>Claves cortas ({@code t}, {@code n}, {@code s}, {@code f}) porque el resultado acaba dentro
 * de una URL en un correo, y algunos clientes parten las líneas muy largas.
 */
final class Pase {

    private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();
    private static final ObjectMapper JSON = new ObjectMapper();

    private Pase() {
    }

    /**
     * @param base origen absoluto donde vive {@code /entrada}, sin barra final.
     * @return la URL completa, o {@code null} si falta el token o la base.
     */
    static String url(String base, String token, String nombre, String sesion, LocalDate fecha) {
        if (base == null || base.isBlank() || token == null || token.isBlank()) {
            return null;
        }
        return base.replaceAll("/+$", "") + "/entrada#" + codificar(token, nombre, sesion, fecha);
    }

    static String codificar(String token, String nombre, String sesion, LocalDate fecha) {
        // LinkedHashMap para que el orden sea t, n, s, f igual que en TypeScript. No afecta a la
        // decodificación, pero hace que las dos implementaciones se puedan comparar de un vistazo.
        Map<String, String> compacto = new LinkedHashMap<>();
        compacto.put("t", token);
        if (nombre != null && !nombre.isBlank()) {
            compacto.put("n", nombre);
        }
        if (sesion != null && !sesion.isBlank()) {
            compacto.put("s", sesion);
        }
        if (fecha != null) {
            compacto.put("f", fecha.toString());
        }
        return URL.encodeToString(JSON.writeValueAsString(compacto).getBytes(StandardCharsets.UTF_8));
    }
}
