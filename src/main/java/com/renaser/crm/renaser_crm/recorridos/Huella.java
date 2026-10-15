package com.renaser.crm.renaser_crm.recorridos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/**
 * Huella de una definición: SHA-256 del JSON canónico (claves ordenadas, sin espacios). Dos definiciones iguales
 * en contenido dan la misma huella aunque se hayan escrito con otro orden; el bot la verifica al recibir la versión.
 * Equivale en Python a {@code json.dumps(x, sort_keys=True, separators=(",", ":"), ensure_ascii=False)}.
 */
public final class Huella {
    private Huella() { }

    public static String de(JsonNode definicion) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonico(definicion).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** JSON con las claves de cada objeto en orden; las listas conservan el suyo. */
    public static String canonico(JsonNode n) {
        StringBuilder sb = new StringBuilder();
        escribir(n, sb);
        return sb.toString();
    }

    private static void escribir(JsonNode n, StringBuilder sb) {
        if (n.isObject()) {
            TreeMap<String, JsonNode> ordenado = new TreeMap<>();
            n.properties().forEach(e -> ordenado.put(e.getKey(), e.getValue()));
            sb.append('{');
            boolean primero = true;
            for (var e : ordenado.entrySet()) {
                if (!primero) sb.append(',');
                primero = false;
                cadena(e.getKey(), sb);
                sb.append(':');
                escribir(e.getValue(), sb);
            }
            sb.append('}');
        } else if (n.isArray()) {
            sb.append('[');
            for (int i = 0; i < n.size(); i++) {
                if (i > 0) sb.append(',');
                escribir(n.get(i), sb);
            }
            sb.append(']');
        } else if (n.isString()) {
            cadena(n.asString(), sb);
        } else {
            sb.append(n.toString());
        }
    }

    private static void cadena(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c);
                }
            }
        }
        sb.append('"');
    }
}
