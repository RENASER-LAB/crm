package com.renaser.crm.renaser_crm.conversaciones.exportar;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;

/**
 * El {@code .xlsx} de la spec 024: una hoja «Contactos» con Número y Nombre. Todo va como texto: el {@code +51…} se
 * conserva y nada se interpreta como fórmula. Escribe en streaming sobre el {@code OutputStream}.
 */
public final class ExcelContactos {

    /** Una fila del archivo. {@code nombre} puede ir vacío. */
    public record Fila(String telefono, String nombre) { }

    private ExcelContactos() {
    }

    public static void escribir(List<Fila> filas, OutputStream salida) throws IOException {
        Workbook libro = new Workbook(salida, "Renaser CRM", "1.0");
        Worksheet hoja = libro.newWorksheet("Contactos");
        hoja.value(0, 0, "Número");
        hoja.value(0, 1, "Nombre");
        hoja.style(0, 0).bold().set();
        hoja.style(0, 1).bold().set();
        hoja.width(0, 18);
        hoja.width(1, 40);
        int r = 1;
        for (Fila f : filas) {
            hoja.value(r, 0, f.telefono());
            hoja.value(r, 1, sinFormula(f.nombre()));
            r++;
        }
        libro.finish();
    }

    /** Un nombre que empieza con = + - @ (o tabulación o retorno) lleva un apóstrofo delante: otra hoja no lo ejecuta. */
    static String sinFormula(String nombre) {
        if (nombre == null || nombre.isEmpty()) return "";
        char c = nombre.charAt(0);
        return (c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r') ? "'" + nombre : nombre;
    }
}
