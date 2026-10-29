package com.renaser.crm.renaser_crm.conversaciones.exportar;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.conversaciones.exportar.ExcelContactos.Fila;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T015: el .xlsx se lee de vuelta: hoja, encabezados, texto puro y apóstrofo anti-fórmula (AC-04). */
class ExcelContactosTest {

    private LectorXlsx.Hoja escribirYLeer(List<Fila> filas) throws Exception {
        var salida = new ByteArrayOutputStream();
        ExcelContactos.escribir(filas, salida);
        return LectorXlsx.leer(salida.toByteArray());
    }

    @Test
    void hojaContactosConEncabezadosYTodoComoTexto() throws Exception {
        var hoja = escribirYLeer(List.of(new Fila("+51987654321", "Rosa Díaz"), new Fila("+51911222333", "")));
        assertThat(hoja.nombre()).isEqualTo("Contactos");
        assertThat(hoja.filas()).containsExactly(List.of("Número", "Nombre"), List.of("+51987654321", "Rosa Díaz"),
                List.of("+51911222333", ""));
        // Ninguna celda es numérica ni fórmula: el +51 se conserva tal cual.
        assertThat(hoja.tipos()).doesNotContain("n", "").doesNotContain("f");
    }

    @Test
    void nombreQueEmpiezaComoFormulaLlevaApostrofo() throws Exception {
        var hoja = escribirYLeer(List.of(new Fila("+51900000001", "=HYPERLINK(\"http://x\")"),
                new Fila("+51900000002", "+51 99"), new Fila("+51900000003", "-1"), new Fila("+51900000004", "@cmd"),
                new Fila("+51900000005", "Normal = ok")));
        assertThat(hoja.filas().stream().skip(1).map(f -> f.get(1))).containsExactly(
                "'=HYPERLINK(\"http://x\")", "'+51 99", "'-1", "'@cmd", "Normal = ok");
    }

    @Test
    void sinFilasSoloEncabezados() throws Exception {
        assertThat(escribirYLeer(List.of()).filas()).containsExactly(List.of("Número", "Nombre"));
    }
}
