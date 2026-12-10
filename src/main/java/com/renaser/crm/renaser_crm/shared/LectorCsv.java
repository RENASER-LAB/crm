package com.renaser.crm.renaser_crm.shared;

import java.util.ArrayList;
import java.util.List;

/**
 * CSV de la vida real: BOM, comillas con separadores y saltos dentro, y separador coma o punto y coma según la cabecera.
 * Devuelve una lista de filas de celdas en texto (la primera es la cabecera) sin las filas que son solo una celda en blanco.
 * Lo usan la importación de clientes (spec 040) y la de listas para difusión (spec 046).
 */
public final class LectorCsv {

    private LectorCsv() {
    }

    public static List<List<String>> leer(String texto) {
        if (texto.startsWith("﻿")) texto = texto.substring(1);
        int fin = texto.indexOf('\n');
        String primera = fin < 0 ? texto : texto.substring(0, fin);
        char separador = primera.chars().filter(c -> c == ';').count() > primera.chars().filter(c -> c == ',').count() ? ';' : ',';
        List<List<String>> tabla = new ArrayList<>();
        List<String> fila = new ArrayList<>();
        StringBuilder celda = new StringBuilder();
        boolean comillas = false;
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (comillas) {
                if (c == '"') {
                    if (i + 1 < texto.length() && texto.charAt(i + 1) == '"') { celda.append('"'); i++; } else comillas = false;
                } else celda.append(c);
            } else if (c == '"') comillas = true;
            else if (c == separador) { fila.add(celda.toString()); celda.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < texto.length() && texto.charAt(i + 1) == '\n') i++;
                fila.add(celda.toString());
                celda.setLength(0);
                tabla.add(fila);
                fila = new ArrayList<>();
            } else celda.append(c);
        }
        if (celda.length() > 0 || !fila.isEmpty()) { fila.add(celda.toString()); tabla.add(fila); }
        return tabla.stream().filter(f -> !(f.size() == 1 && f.getFirst().isBlank())).toList();
    }
}
