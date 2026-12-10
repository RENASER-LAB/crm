package com.renaser.crm.renaser_crm.difusiones.infraestructura;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.springframework.stereotype.Component;

/**
 * Lee la <b>primera hoja</b> de un {@code .xlsx} como una tabla de textos (spec 046, FR-001), con la misma forma que el
 * lector CSV: una lista de filas, cada una con sus celdas en texto y la cabecera en la primera. Un {@code .xls} antiguo, un
 * libro protegido o un archivo que no es un libro de Excel se rechazan con 415 y una línea que dice qué hacer.
 *
 * <p>Los números se leen sin notación científica ni decimales de más (un celular es un número para Excel); VERDADERO y
 * FALSO, como «verdadero» y «falso». Una fecha de Excel es un número de serie: quien la usa ({@code FechaDeAceptacion}) lo
 * entiende. Si la librería informa el formato de la celda como fecha, se lee como {@code aaaa-mm-dd}.
 */
@Component
public class LectorDeExcel {

    static final String MENSAJE = "Solo se admite .xlsx o CSV: en Excel usa «Guardar como» y elige «Libro de Excel (.xlsx)» o «CSV UTF-8».";

    /** @param nombre el nombre del archivo, solo para reconocer un {@code .xls} antiguo */
    public List<List<String>> leer(String nombre, byte[] contenido) {
        if (nombre != null && nombre.toLowerCase(Locale.ROOT).endsWith(".xls") || esXlsAntiguo(contenido)) {
            throw rechazo(MENSAJE);
        }
        try (var libro = new ReadableWorkbook(new ByteArrayInputStream(contenido))) {
            var hoja = libro.getFirstSheet();
            List<List<String>> tabla = new ArrayList<>();
            try (var filas = hoja.openStream()) {
                filas.forEach(f -> tabla.add(celdas(f)));
            }
            return tabla;
        } catch (IOException | RuntimeException e) {
            if (e instanceof RechazoConCodigoException r) {
                throw r;
            }
            throw rechazo("No se pudo leer el archivo como un libro de Excel (.xlsx), o no tiene hojas o está protegido. "
                    + MENSAJE);
        }
    }

    private static List<String> celdas(Row fila) {
        List<String> celdas = new ArrayList<>();
        for (int c = 0; c < fila.getCellCount(); c++) {
            celdas.add(fila.getOptionalCell(c).map(LectorDeExcel::texto).orElse(""));
        }
        return celdas;
    }

    private static String texto(Cell celda) {
        if (celda.getType() == CellType.NUMBER && celda.getValue() instanceof BigDecimal numero) {
            if (esFormatoDeFecha(celda.getDataFormatString())) {
                return Optional.ofNullable(celda.asDate()).map(d -> d.toLocalDate().toString()).orElse("");
            }
            BigDecimal limpio = numero.stripTrailingZeros();
            return (limpio.scale() < 0 ? limpio.setScale(0) : limpio).toPlainString();
        }
        if (celda.getType() == CellType.BOOLEAN && celda.getValue() instanceof Boolean si) {
            return si ? "verdadero" : "falso"; // Excel guarda VERDADERO/FALSO como booleano
        }
        String texto = celda.getText();
        return texto == null ? "" : texto;
    }

    private static boolean esFormatoDeFecha(String formato) {
        if (formato == null) {
            return false;
        }
        String f = formato.toLowerCase(Locale.ROOT).replaceAll("\"[^\"]*\"|\\[[^]]*]|\\\\.", "");
        return f.contains("y") || f.contains("d") && !f.contains("0");
    }

    private static boolean esXlsAntiguo(byte[] c) {
        return c.length > 3 && (c[0] & 0xFF) == 0xD0 && (c[1] & 0xFF) == 0xCF && c[2] == 0x11 && (c[3] & 0xFF) == 0xE0;
    }

    private static RechazoConCodigoException rechazo(String mensaje) {
        return new RechazoConCodigoException(415, "formato_no_admitido", mensaje);
    }
}
