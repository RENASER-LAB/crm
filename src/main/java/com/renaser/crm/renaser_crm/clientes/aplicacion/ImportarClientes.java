package com.renaser.crm.renaser_crm.clientes.aplicacion;

import com.renaser.crm.renaser_crm.clientes.dominio.ClienteDeMarca;
import com.renaser.crm.renaser_crm.clientes.dominio.OrigenDeCliente;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Importar clientes desde un CSV (spec 040, C8, FR-36 y FR-37): columnas {@code telefono} y {@code programa} obligatorias, {@code fecha} y {@code nombre}
 * opcionales; separador coma o punto y coma; UTF-8. Con {@code simular} devuelve el informe <b>sin escribir</b>. Los teléfonos se normalizan como en todo el
 * CRM y uno que no se puede normalizar se rechaza (no se adivina). No crea contactos ni conversaciones y no reactiva a quien pidió la baja. Hasta 5 000
 * filas. El informe no repite teléfonos completos. Un {@code .xlsx} todavía no se admite: se pide guardarlo como CSV.
 */
@Service
public class ImportarClientes {

    public static final int MAXIMO_FILAS = 5000;

    public record Fila(int fila, String resultado, String motivo, String programa, String telefono) {
    }

    public record Informe(boolean simulacion, int filas, int altas, int actualizaciones, int duplicadas, int rechazadas, List<Fila> detalle) {
    }

    private static final DateTimeFormatter DIA_MES_ANIO = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT);

    private final GestionClientes clientes;
    private final RepositorioDeClientes repositorio;
    private final ConsultaDeMarcas marcas;
    private final TelefonoNormalizador telefonos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public ImportarClientes(GestionClientes clientes, RepositorioDeClientes repositorio, ConsultaDeMarcas marcas, TelefonoNormalizador telefonos,
                            AuditoriaService auditoria, Clock reloj) {
        this.clientes = clientes;
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.telefonos = telefonos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Informe importar(UUID marcaId, String nombreArchivo, byte[] contenido, boolean simular, String actor) {
        var marca = marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        if (!simular && marca.archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para importar clientes.");
        }
        if (esXlsx(nombreArchivo, contenido)) {
            throw new RechazoConCodigoException(415, "formato_no_admitido",
                    "Por ahora solo se admite CSV: en Excel usa «Guardar como» y elige «CSV UTF-8 (delimitado por comas)».");
        }
        List<List<String>> tabla = leerCsv(new String(contenido, StandardCharsets.UTF_8));
        if (tabla.isEmpty()) throw new RechazoConCodigoException(422, "columnas_faltantes", "El archivo está vacío.");
        List<String> cabecera = tabla.getFirst().stream().map(ImportarClientes::clave).toList();
        int colTelefono = cabecera.indexOf("telefono"), colPrograma = cabecera.indexOf("programa"), colFecha = cabecera.indexOf("fecha");
        if (colTelefono < 0 || colPrograma < 0) {
            throw new RechazoConCodigoException(422, "columnas_faltantes", "Faltan columnas: el archivo necesita «telefono» y «programa» (y, si quieres, «fecha» y «nombre»).");
        }
        List<List<String>> filas = tabla.subList(1, tabla.size()).stream().filter(f -> f.stream().anyMatch(c -> !c.isBlank())).toList();
        if (filas.size() > MAXIMO_FILAS) {
            throw new RechazoConCodigoException(422, "demasiadas_filas", "El archivo tiene " + filas.size() + " filas: el máximo es " + MAXIMO_FILAS + ".");
        }
        LocalDate hoy = LocalDate.ofInstant(reloj.instant(), ZoneId.of("America/Lima"));
        List<Fila> detalle = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        int altas = 0, actualizaciones = 0, duplicadas = 0, rechazadas = 0;
        for (int i = 0; i < filas.size(); i++) {
            List<String> f = filas.get(i);
            int numero = i + 2; // la fila 1 es la cabecera
            String crudo = celda(f, colTelefono), programa = celda(f, colPrograma).strip(), textoFecha = colFecha < 0 ? "" : celda(f, colFecha).strip();
            String telefono;
            try {
                telefono = telefonos.normalizar(crudo);
            } catch (TelefonoInvalidoException e) {
                detalle.add(new Fila(numero, "RECHAZADA", "telefono_invalido", programa, null));
                rechazadas++;
                continue;
            }
            String enmascarado = Telefonos.enmascarar(telefono);
            if (programa.isEmpty()) { detalle.add(new Fila(numero, "RECHAZADA", "falta_programa", programa, enmascarado)); rechazadas++; continue; }
            if (programa.codePointCount(0, programa.length()) > ClienteDeMarca.PROGRAMA_MAXIMO) {
                detalle.add(new Fila(numero, "RECHAZADA", "programa_largo", programa.substring(0, 40) + "…", enmascarado));
                rechazadas++;
                continue;
            }
            LocalDate fecha = null;
            if (!textoFecha.isEmpty()) {
                fecha = parsear(textoFecha);
                if (fecha == null) { detalle.add(new Fila(numero, "RECHAZADA", "fecha_mal_escrita", programa, enmascarado)); rechazadas++; continue; }
                if (fecha.isAfter(hoy)) { detalle.add(new Fila(numero, "RECHAZADA", "fecha_futura", programa, enmascarado)); rechazadas++; continue; }
            }
            if (!vistos.add(telefono + "|" + programa)) {
                detalle.add(new Fila(numero, "DUPLICADA", "repetida_en_el_archivo", programa, enmascarado));
                duplicadas++;
                continue;
            }
            boolean existe = repositorio.cliente(marcaId, telefono, programa).isPresent();
            if (!simular) clientes.poner(marcaId, telefono, programa, fecha, null, OrigenDeCliente.IMPORTACION, null, actor);
            detalle.add(new Fila(numero, existe ? "ACTUALIZACION" : "ALTA", null, programa, enmascarado));
            if (existe) actualizaciones++; else altas++;
        }
        if (!simular) {
            auditoria.registrar(actor, Acciones.CLIENTES_IMPORTADOS, "marca", marcaId, null, "altas=" + altas + "; actualizaciones=" + actualizaciones
                    + "; rechazadas=" + rechazadas);
        }
        return new Informe(simular, filas.size(), altas, actualizaciones, duplicadas, rechazadas, detalle);
    }

    private static boolean esXlsx(String nombre, byte[] c) {
        return nombre != null && nombre.toLowerCase(Locale.ROOT).endsWith(".xlsx") || c.length > 3 && c[0] == 'P' && c[1] == 'K' && c[2] == 3;
    }

    private static String celda(List<String> fila, int columna) {
        return columna >= 0 && columna < fila.size() ? fila.get(columna) : "";
    }

    private static LocalDate parsear(String texto) {
        try {
            return LocalDate.parse(texto);
        } catch (RuntimeException e) {
            try {
                return LocalDate.parse(texto, DIA_MES_ANIO);
            } catch (RuntimeException ex) {
                return null;
            }
        }
    }

    /** El nombre de una columna sin tildes, en minúsculas y sin espacios: «Teléfono» y «telefono» son la misma. */
    private static String clave(String c) {
        return Normalizer.normalize(c == null ? "" : c, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }

    /** CSV de la vida real: BOM, comillas con separadores y saltos dentro, y separador coma o punto y coma según la cabecera. */
    static List<List<String>> leerCsv(String texto) {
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
