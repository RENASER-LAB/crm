package com.renaser.crm.renaser_crm.agente.dominio;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Un documento del segundo cerebro de una marca (spec 041, FR-10): lo que el agente consulta además de las preguntas frecuentes de la marca.
 * {@code siempre} lo mete al contexto sin esperar a que coincida una palabra; {@code revision} sube con cada cambio y es lo que el bot reconoce.
 */
public record DocumentoDelCerebro(UUID id, UUID marcaId, Tipo tipo, String titulo, String texto, List<String> palabras, boolean siempre,
                                  boolean activo, int revision, Instant creadaEn, Instant actualizadaEn) {

    public enum Tipo { CEREBRO, OBJECION }

    public static final int TITULO_MAXIMO = 120;
    public static final int TEXTO_MAXIMO = 4000;
    public static final int PALABRAS_MAXIMO = 20;
    public static final int PALABRA_MINIMA = 2;
    public static final int PALABRA_MAXIMA = 40;
    /** Documentos activos por marca. */
    public static final int ACTIVOS_MAXIMO = 200;

    /** Las palabras como las escribió el equipo, sin espacios de más y sin repetir (sin tildes ni mayúsculas), en el orden en que llegaron. */
    public static List<String> limpiar(List<String> crudas) {
        Map<String, String> unicas = new LinkedHashMap<>();
        if (crudas != null) {
            for (String cruda : crudas) {
                if (cruda == null) continue;
                String normal = Normalizer.normalize(cruda, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                        .replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
                if (!normal.isEmpty()) unicas.putIfAbsent(normal, cruda.strip().replaceAll("\\s+", " "));
            }
        }
        return new ArrayList<>(unicas.values());
    }
}
