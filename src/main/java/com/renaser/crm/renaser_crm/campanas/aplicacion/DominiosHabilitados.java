package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Desde qué dominios puede inscribir una landing (specs/033, paso 4): los mismos que abre {@code api.CorsConfig} con
 * {@code CORS_ORIGENES} más los dominios propios de las landings. Se lee la misma configuración en vez de depender de
 * {@code CorsConfig}, que es de otro módulo.
 *
 * <p>Solo se lee. Habilitar un dominio desde el CRM es de la spec 034.
 */
@Component
public class DominiosHabilitados {

    private final Set<String> origenes;
    private final boolean todos;

    public DominiosHabilitados(@Value("${renaser.cors.origenes:}") String configurados,
                               @Value("${renaser.campanas.dominio-landings:}") String dominioLandings,
                               @Value("${renaser.campanas.otros-dominios-landings:}") String otrosDominios) {
        Set<String> lista = new LinkedHashSet<>();
        Arrays.stream(configurados.split(",")).map(DominiosHabilitados::origen).filter(o -> o != null)
                .forEach(lista::add);
        lista.add(origen(dominioLandings));
        Arrays.stream(otrosDominios.split(",")).map(DominiosHabilitados::origen).forEach(lista::add);
        lista.remove(null);
        this.todos = Arrays.stream(configurados.split(",")).map(String::trim).anyMatch("*"::equals);
        this.origenes = Set.copyOf(lista);
    }

    /** El navegador deja que una página de {@code dominio} registre en el CRM. */
    public boolean habilitado(String dominio) {
        String o = origen(dominio);
        return o != null && (todos || origenes.contains(o));
    }

    /** {@code renaser.systeme.io} o {@code https://renaser.systeme.io/} → {@code https://renaser.systeme.io}. */
    static String origen(String valor) {
        if (valor == null || valor.isBlank() || "*".equals(valor.trim())) {
            return null;
        }
        String o = valor.trim().toLowerCase(Locale.ROOT).replaceAll("/+$", "");
        return o.startsWith("http://") || o.startsWith("https://") ? o : "https://" + o;
    }
}
