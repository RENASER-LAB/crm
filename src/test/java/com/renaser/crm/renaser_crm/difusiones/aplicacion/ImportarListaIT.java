package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ImportarLista.Resultado;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.dhatim.fastexcel.Workbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Importar una lista (spec 046, C-03): simular no escribe nada, guardar sí, y no crea contactos ni reactiva bajas. AC-01. */
class ImportarListaIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");

    @Autowired ImportarLista importar;

    static final String CINCO_FILAS = """
            Nombre,Teléfono,Acepto,Fecha_Aceptación
            Ana Pérez,987654321,Sí,3/11/2026
            Beto,912345678,si,
            Carla Díaz,+51 955 555 555,X,2026-11-04
            Diego,933333333,no,
            Elena,12345,sí,
            """;

    static byte[] csv(String texto) {
        return texto.getBytes(StandardCharsets.UTF_8);
    }

    long cuenta(String tabla) {
        return jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single();
    }

    @Test
    @DisplayName("AC-01: simular con 3 sí, 1 no y 1 teléfono inválido informa y no guarda nada")
    void ac01_simularNoEscribeNada() {
        var informe = importar.importar(MARCA, null, "lista.csv", csv(CINCO_FILAS), true, "CONSOLA");

        assertThat(informe.simulacion()).isTrue();
        assertThat(informe.listaId()).isNull();
        assertThat(informe.filas()).isEqualTo(5);
        assertThat(informe.aceptaron()).isEqualTo(3);
        assertThat(informe.noAceptaron()).isEqualTo(1);
        assertThat(informe.invalidos()).isEqualTo(1);
        assertThat(informe.duplicados()).isZero();
        assertThat(informe.conBaja()).isZero();
        assertThat(informe.detalle()).filteredOn(f -> f.resultado() == Resultado.INVALIDO)
                .singleElement().satisfies(f -> {
                    assertThat(f.fila()).isEqualTo(6);
                    assertThat(f.motivo()).isEqualTo("telefono_invalido");
                });
        assertThat(cuenta("lista_importada")).isZero();
        assertThat(cuenta("persona_importada")).isZero();
        assertThat(cuenta("auditoria")).isZero();
    }

    @Test
    @DisplayName("el informe no repite ningún teléfono")
    void elInformeNoTraeTelefonos() {
        var informe = importar.importar(MARCA, null, "lista.csv", csv(CINCO_FILAS), true, "CONSOLA");

        assertThat(informe.toString()).doesNotContain("987654321", "912345678", "955555555", "933333333", "12345");
    }

    @Test
    @DisplayName("guardar deja la lista y a las 4 personas válidas (incluida la del «no»), con su fila y su fecha")
    void guardarDejaLaLista() {
        var informe = importar.importar(MARCA, "  Asistentes 2026  ", "C:\\datos\\lista.csv", csv(CINCO_FILAS), false, "CONSOLA");

        assertThat(informe.simulacion()).isFalse();
        assertThat(informe.listaId()).isNotNull();
        var lista = jdbc.sql("select nombre, archivo, filas, aceptaron, creado_por from crm.lista_importada where id = ?")
                .param(informe.listaId()).query().singleRow();
        assertThat(lista).containsEntry("nombre", "Asistentes 2026").containsEntry("archivo", "lista.csv")
                .containsEntry("filas", 5).containsEntry("aceptaron", 3).containsEntry("creado_por", "CONSOLA");
        assertThat(cuenta("persona_importada")).isEqualTo(4);
        var ana = jdbc.sql("select nombre, acepto, fila, fecha_aceptacion from crm.persona_importada where telefono_normalizado = '+51987654321'")
                .query().singleRow();
        assertThat(ana).containsEntry("nombre", "Ana Pérez").containsEntry("acepto", true).containsEntry("fila", 2)
                .containsEntry("fecha_aceptacion", "2026-11-03");
        assertThat(jdbc.sql("select acepto from crm.persona_importada where telefono_normalizado = '+51933333333'")
                .query(Boolean.class).single()).isFalse();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'LISTA_IMPORTADA'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("un número repetido en el archivo cuenta una sola vez; el separador punto y coma también se lee")
    void repetidosYPuntoYComa() {
        var informe = importar.importar(MARCA, "L", "lista.csv",
                csv("telefono;acepto\n987654321;sí\n+51987654321;sí\n912345678;no\n"), true, "CONSOLA");

        assertThat(informe.filas()).isEqualTo(3);
        assertThat(informe.aceptaron()).isEqualTo(1);
        assertThat(informe.duplicados()).isEqualTo(1);
        assertThat(informe.noAceptaron()).isEqualTo(1);
    }

    @Test
    @DisplayName("importar no crea contactos ni reactiva la baja: la persona con baja se informa y se guarda tal cual")
    void noReactivaBajas() {
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, '+51912345678', 'BAJA', 'prueba', ?)")
                .params(UUID.randomUUID(), Timestamp.from(Instant.now())).update();

        var informe = importar.importar(MARCA, "L", "lista.csv", csv(CINCO_FILAS), false, "CONSOLA");

        assertThat(informe.conBaja()).isEqualTo(1);
        assertThat(informe.aceptaron()).isEqualTo(2);
        assertThat(cuenta("supresion_global")).isEqualTo(1);
        assertThat(cuenta("asistente")).isZero();
        assertThat(cuenta("conversacion_contacto")).isZero();
        assertThat(cuenta("contacto_etiqueta")).isZero();
    }

    @Test
    @DisplayName("lee un .xlsx: primera hoja, celulares como número y «verdadero»")
    void leeXlsx() throws Exception {
        var salida = new ByteArrayOutputStream();
        try (Workbook libro = new Workbook(salida, "prueba", "1.0")) {
            var hoja = libro.newWorksheet("Lista");
            hoja.value(0, 0, "Celular");
            hoja.value(0, 1, "Consentimiento");
            hoja.value(0, 2, "Nombre");
            hoja.value(1, 0, 987654321L);
            hoja.value(1, 1, true);
            hoja.value(1, 2, "Ana");
            hoja.value(2, 0, "912345678");
            hoja.value(2, 1, "NO");
            libro.newWorksheet("Otra").value(0, 0, "ignorada");
        }

        var informe = importar.importar(MARCA, "Excel", "lista.xlsx", salida.toByteArray(), false, "CONSOLA");

        assertThat(informe.aceptaron()).isEqualTo(1);
        assertThat(informe.noAceptaron()).isEqualTo(1);
        assertThat(cuenta("persona_importada")).isEqualTo(2);
    }

    @Test
    @DisplayName("un .xls se rechaza con 415")
    void rechazaXls() {
        assertThatThrownBy(() -> importar.importar(MARCA, "L", "lista.xls", new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0}, true, "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getEstado()).isEqualTo(415));
    }

    @Test
    @DisplayName("sin columna de teléfono o de acepto se rechaza con 422 y dice cuál falta")
    void faltanColumnas() {
        assertThatThrownBy(() -> importar.importar(MARCA, "L", "lista.csv", csv("nombre,acepto\nAna,sí\n"), true, "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(422);
                    assertThat(e.getCodigo()).isEqualTo("columnas_faltantes");
                    assertThat(e.getMessage()).contains("telefono");
                });
    }

    @Test
    @DisplayName("más de 5 000 filas se rechaza con 422")
    void demasiadasFilas() {
        var texto = new StringBuilder("telefono,acepto\n");
        for (int i = 0; i < 5001; i++) {
            texto.append("9").append(String.format("%08d", i)).append(",sí\n");
        }

        assertThatThrownBy(() -> importar.importar(MARCA, "L", "lista.csv", csv(texto.toString()), true, "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("demasiadas_filas"));
    }

    @Test
    @DisplayName("guardar exige nombre, y una marca archivada no recibe listas")
    void nombreYMarcaArchivada() {
        assertThatThrownBy(() -> importar.importar(MARCA, " ", "lista.csv", csv(CINCO_FILAS), false, "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("nombre_invalido"));
        jdbc.sql("update crm.marca set archivada_en = ? where id = ?").params(Timestamp.from(Instant.now()), MARCA).update();
        assertThatThrownBy(() -> importar.importar(MARCA, "L", "lista.csv", csv(CINCO_FILAS), false, "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("marca_archivada"));
    }
}
