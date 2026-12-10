package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.dominio.AceptoSi;
import com.renaser.crm.renaser_crm.difusiones.dominio.ColumnasDeLista;
import com.renaser.crm.renaser_crm.difusiones.dominio.FechaDeAceptacion;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc.PersonaGuardada;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.LectorDeExcel;
import com.renaser.crm.renaser_crm.shared.LectorCsv;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Importar una lista de números con su «acepto» desde un {@code .xlsx} o un CSV (spec 046, FR-001 a FR-006). Con
 * {@code simular} devuelve el informe <b>sin escribir nada</b>. Hasta 5 000 filas; las columnas se reconocen por nombre.
 * Los teléfonos se normalizan como en todo el CRM y uno que no se puede normalizar se rechaza con su fila (no se adivina).
 * El informe no lleva teléfonos. Cada persona guarda su fila, el nombre del archivo y la fecha de aceptación si vino; quién
 * importó y cuándo quedan en la lista. No crea contactos ni conversaciones y no reactiva a quien tiene la baja: la baja se
 * vuelve a mirar al armar cada público y el bot la filtra otra vez al enviar.
 */
@Service
public class ImportarLista {

    public static final int MAXIMO_FILAS = 5000;
    private static final int MAXIMO_NOMBRE = 120;

    public enum Resultado { ACEPTO, NO_ACEPTO, DUPLICADO, INVALIDO, BAJA }

    /** @param fila el número de fila en el archivo (la 1 es la cabecera); sin teléfono: el informe no los repite */
    public record Fila(int fila, Resultado resultado, String motivo) {
    }

    /** @param listaId nulo si fue una simulación */
    public record Informe(boolean simulacion, UUID listaId, int filas, int aceptaron, int noAceptaron, int duplicados,
                          int invalidos, int conBaja, List<Fila> detalle) {
    }

    private final DifusionesJdbc jdbc;
    private final LectorDeExcel excel;
    private final ConsultaDeMarcas marcas;
    private final TelefonoNormalizador telefonos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public ImportarLista(DifusionesJdbc jdbc, LectorDeExcel excel, ConsultaDeMarcas marcas, TelefonoNormalizador telefonos,
                         AuditoriaService auditoria, Clock reloj) {
        this.jdbc = jdbc;
        this.excel = excel;
        this.marcas = marcas;
        this.telefonos = telefonos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Informe importar(UUID marcaId, String nombreLista, String nombreArchivo, byte[] contenido, boolean simular,
                            String actor) {
        var marca = marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        String nombre = nombreLista == null ? "" : nombreLista.strip();
        if (!simular) {
            if (marca.archivada()) {
                throw new RechazoConCodigoException(409, "marca_archivada",
                        "La marca está archivada: restáurala para importar una lista.");
            }
            if (nombre.isEmpty() || nombre.length() > MAXIMO_NOMBRE) {
                throw new RechazoConCodigoException(422, "nombre_invalido",
                        "Ponle un nombre a la lista (hasta " + MAXIMO_NOMBRE + " letras).");
            }
        }
        List<List<String>> tabla = leer(nombreArchivo, contenido);
        if (tabla.isEmpty()) {
            throw new RechazoConCodigoException(422, "columnas_faltantes", "El archivo está vacío.");
        }
        ColumnasDeLista columnas;
        try {
            columnas = ColumnasDeLista.reconocer(tabla.getFirst());
        } catch (ColumnasDeLista.Faltan e) {
            throw new RechazoConCodigoException(422, "columnas_faltantes", e.getMessage());
        }
        int filasConDatos = (int) tabla.stream().skip(1).filter(f -> f.stream().anyMatch(c -> !c.isBlank())).count();
        if (filasConDatos > MAXIMO_FILAS) {
            throw new RechazoConCodigoException(422, "demasiadas_filas",
                    "El archivo tiene " + filasConDatos + " filas: el máximo es " + MAXIMO_FILAS + ".");
        }

        Set<String> bajas = jdbc.bajas();
        Set<String> vistos = new HashSet<>();
        List<Fila> detalle = new ArrayList<>();
        List<PersonaGuardada> guardar = new ArrayList<>();
        int aceptaron = 0, noAceptaron = 0, duplicados = 0, invalidos = 0, conBaja = 0;
        for (int i = 1; i < tabla.size(); i++) {
            List<String> f = tabla.get(i);
            if (f.stream().allMatch(String::isBlank)) {
                continue;
            }
            int fila = i + 1; // la fila 1 es la cabecera
            String telefono;
            try {
                telefono = telefonos.normalizar(celda(f, columnas.telefono()));
            } catch (TelefonoInvalidoException e) {
                detalle.add(new Fila(fila, Resultado.INVALIDO, "telefono_invalido"));
                invalidos++;
                continue;
            }
            if (!vistos.add(telefono)) {
                detalle.add(new Fila(fila, Resultado.DUPLICADO, "repetida_en_el_archivo"));
                duplicados++;
                continue;
            }
            boolean acepto = AceptoSi.es(celda(f, columnas.acepto()));
            guardar.add(new PersonaGuardada(telefono, nombreDe(celda(f, columnas.nombre())), acepto, fila,
                    FechaDeAceptacion.normalizar(celda(f, columnas.fechaAceptacion()))));
            if (!acepto) {
                detalle.add(new Fila(fila, Resultado.NO_ACEPTO, null));
                noAceptaron++;
            } else if (bajas.contains(telefono)) {
                detalle.add(new Fila(fila, Resultado.BAJA, "tiene_la_baja"));
                conBaja++;
            } else {
                detalle.add(new Fila(fila, Resultado.ACEPTO, null));
                aceptaron++;
            }
        }
        int filas = detalle.size();
        if (simular) {
            return new Informe(true, null, filas, aceptaron, noAceptaron, duplicados, invalidos, conBaja, detalle);
        }
        UUID listaId = Uuid7.nuevo();
        jdbc.crearLista(listaId, marcaId, nombre, archivoSeguro(nombreArchivo), filas, aceptaron, actor, reloj.instant());
        jdbc.agregarPersonas(listaId, guardar);
        auditoria.registrar(actor, Acciones.LISTA_IMPORTADA, "lista_importada", listaId, null,
                "filas=" + filas + "; aceptaron=" + aceptaron + "; noAceptaron=" + noAceptaron + "; duplicados=" + duplicados
                        + "; invalidos=" + invalidos + "; conBaja=" + conBaja);
        return new Informe(false, listaId, filas, aceptaron, noAceptaron, duplicados, invalidos, conBaja, detalle);
    }

    private List<List<String>> leer(String nombreArchivo, byte[] contenido) {
        String nombre = nombreArchivo == null ? "" : nombreArchivo.toLowerCase(java.util.Locale.ROOT);
        boolean zip = contenido.length > 3 && contenido[0] == 'P' && contenido[1] == 'K' && contenido[2] == 3;
        if (nombre.endsWith(".csv") || nombre.endsWith(".txt")) {
            return LectorCsv.leer(new String(contenido, StandardCharsets.UTF_8));
        }
        return nombre.endsWith(".xlsx") || nombre.endsWith(".xls") || zip ? excel.leer(nombreArchivo, contenido)
                : LectorCsv.leer(new String(contenido, StandardCharsets.UTF_8));
    }

    private static String celda(List<String> fila, int columna) {
        return columna >= 0 && columna < fila.size() ? fila.get(columna) : "";
    }

    /** El nombre de la persona sin saltos de línea ni caracteres de control, de hasta 120 letras. */
    private static String nombreDe(String celda) {
        String limpio = celda.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        return limpio.length() > MAXIMO_NOMBRE ? limpio.substring(0, MAXIMO_NOMBRE) : limpio;
    }

    private static String archivoSeguro(String nombre) {
        String limpio = nombre == null ? "" : nombre.replaceAll("[\\p{Cntrl}]", "").strip();
        String sinRuta = limpio.substring(Math.max(limpio.lastIndexOf('/'), limpio.lastIndexOf('\\')) + 1);
        return sinRuta.isEmpty() ? "lista" : sinRuta.length() > 200 ? sinRuta.substring(0, 200) : sinRuta;
    }
}
