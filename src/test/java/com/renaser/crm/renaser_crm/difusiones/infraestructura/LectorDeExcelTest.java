package com.renaser.crm.renaser_crm.difusiones.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LectorDeExcelTest {

    private final LectorDeExcel lector = new LectorDeExcel();

    static byte[] xlsx(String[]... filas) throws Exception {
        var salida = new ByteArrayOutputStream();
        try (Workbook libro = new Workbook(salida, "prueba", "1.0")) {
            var hoja = libro.newWorksheet("Lista");
            for (int f = 0; f < filas.length; f++) {
                for (int c = 0; c < filas[f].length; c++) {
                    if (filas[f][c] != null) hoja.value(f, c, filas[f][c]);
                }
            }
            var segunda = libro.newWorksheet("Otra");
            segunda.value(0, 0, "no debe leerse");
        }
        return salida.toByteArray();
    }

    @Test
    @DisplayName("lee la primera hoja como tabla de textos y deja las celdas vacías en blanco")
    void leeLaPrimeraHoja() throws Exception {
        byte[] archivo = xlsx(new String[] {"Teléfono", "Nombre", "Acepto"},
                new String[] {"987654321", "Ana", "Sí"}, new String[] {"912345678", null, "no"});

        List<List<String>> tabla = lector.leer("lista.xlsx", archivo);

        assertThat(tabla).hasSize(3);
        assertThat(tabla.get(0)).containsExactly("Teléfono", "Nombre", "Acepto");
        assertThat(tabla.get(1)).containsExactly("987654321", "Ana", "Sí");
        assertThat(tabla.get(2)).containsExactly("912345678", "", "no");
    }

    @Test
    @DisplayName("un celular guardado como número se lee entero, sin notación científica")
    void leeNumerosEnteros() throws Exception {
        var salida = new ByteArrayOutputStream();
        try (Workbook libro = new Workbook(salida, "prueba", "1.0")) {
            var hoja = libro.newWorksheet("Lista");
            hoja.value(0, 0, "telefono");
            hoja.value(1, 0, 51987654321L);
        }

        assertThat(lector.leer("lista.xlsx", salida.toByteArray()).get(1)).containsExactly("51987654321");
    }

    @Test
    @DisplayName("una casilla VERDADERO de Excel se lee como «verdadero»")
    void leeBooleanos() throws Exception {
        var salida = new ByteArrayOutputStream();
        try (Workbook libro = new Workbook(salida, "prueba", "1.0")) {
            var hoja = libro.newWorksheet("Lista");
            hoja.value(0, 0, "acepto");
            hoja.value(1, 0, true);

        }

        assertThat(lector.leer("lista.xlsx", salida.toByteArray()).get(1)).containsExactly("verdadero");
    }

    @Test
    @DisplayName("un .xls antiguo se rechaza con 415 y dice qué hacer")
    void rechazaXls() {
        assertThatThrownBy(() -> lector.leer("lista.xls", new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0}))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(415);
                    assertThat(e.getMessage()).contains(".xlsx").contains("CSV");
                });
    }

    @Test
    @DisplayName("un archivo que no es un libro de Excel se rechaza con 415")
    void rechazaLoQueNoEsExcel() {
        assertThatThrownBy(() -> lector.leer("lista.xlsx", "esto no es un zip".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getEstado()).isEqualTo(415));
    }
}
