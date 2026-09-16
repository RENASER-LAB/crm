package com.renaser.crm.renaser_crm.correo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Fija el formato del pase contra la implementación de TypeScript que lo <b>decodifica</b>.
 *
 * <p>Es el punto de integración más frágil de todo el correo: si Java y TypeScript dejan de
 * coincidir, el enlace del correo abre una entrada en blanco y nadie se entera hasta que alguien
 * está en la puerta. El fixture de abajo no está escrito a mano: salió de
 * {@code codificarPase()} corriendo en el navegador sobre la landing real.
 */
class PaseTest {

    /** Token real firmado por el backend, con su pase tal y como lo generó el TypeScript. */
    private static final String TOKEN =
            "eyJ2IjoxLCJ0IjoiNmE5OTQwMjgtMTFmNC00NzMxLThiMmMtZjhkMGM1MTJhYmY3IiwiYSI6ImZhNWI0"
            + "MjhjLTA1M2MtNDZmZi04YTBhLWEwZTdhNmM1MTIxOSIsImQiOiIxNzVjZGFmMy04MjFlLTRlNzQtYWNi"
            + "NC1hODAwNDE5ZjhlODEiLCJlIjoxNzg5NjEwNDAwfQ.aOgAISYRLI0X6Af6v1NYfwC0JEDJBSUw2jShO"
            + "NI5wIGTYHw4Vz0IU6Y-zTf1C-It1ReKUBy-vO1dYRa3SIrOBw";

    private static final String NOMBRE = "Andy Prueba Navegador";
    private static final String SESION = "Riqueza con Propósito — Miércoles 16 de septiembre";
    private static final LocalDate FECHA = LocalDate.of(2026, 9, 16);

    /** Lo que produjo `codificarPase()` en el navegador para esos mismos cuatro valores. */
    private static final String PASE_DEL_TYPESCRIPT =
            "eyJ0IjoiZXlKMklqb3hMQ0owSWpvaU5tRTVPVFF3TWpndE1URm1OQzAwTnpNeExUaGlNbU10Wmpoa01HTT"
            + "FNVEpoWW1ZM0lpd2lZU0k2SW1aaE5XSTBNamhqTFRBMU0yTXRORFptWmkwNFlUQmhMV0V3WlRkaE5tTT"
            + "FNVEl4T1NJc0ltUWlPaUl4TnpWalpHRm1NeTA0TWpGbExUUmxOelF0WVdOaU5DMWhPREF3TkRFNVpqaG"
            + "xPREVpTENKbElqb3hOemc1TmpFd05EQXdmUS5hT2dBSVNZUkxJMFg2QWY2djFOWWZ3QzBKRURKQlNVdz"
            + "JqU2hPTkk1d0lHVFlIdzRWejBJVTZZLXpUZjFDLUl0MVJlS1VCeS12TzFkWVJhM1NJck9CdyIsIm4iOi"
            + "JBbmR5IFBydWViYSBOYXZlZ2Fkb3IiLCJzIjoiUmlxdWV6YSBjb24gUHJvcMOzc2l0byDigJQgTWnDqX"
            + "Jjb2xlcyAxNiBkZSBzZXB0aWVtYnJlIiwiZiI6IjIwMjYtMDktMTYifQ";

    @Test
    @DisplayName("el pase de Java es byte a byte el mismo que el de TypeScript")
    void coincideConElTypeScript() {
        assertThat(Pase.codificar(TOKEN, NOMBRE, SESION, FECHA)).isEqualTo(PASE_DEL_TYPESCRIPT);
    }

    @Test
    @DisplayName("las tildes y el guion largo sobreviven al viaje")
    void elUtf8NoSeRompe() {
        String json = decodificar(Pase.codificar(TOKEN, "María Ñuñez", SESION, FECHA));

        assertThat(json).contains("María Ñuñez");
        assertThat(json).contains("Propósito");
        assertThat(json).contains("—");
    }

    @Test
    @DisplayName("los campos que no se saben no viajan vacíos")
    void omiteLoQueNoHay() {
        String json = decodificar(Pase.codificar(TOKEN, null, null, null));

        assertThat(json).doesNotContain("\"n\"").doesNotContain("\"s\"").doesNotContain("\"f\"");
        assertThat(json).startsWith("{\"t\":");
    }

    @Test
    @DisplayName("base64url: ni + ni / ni relleno, que romperían la URL")
    void esBase64Url() {
        assertThat(Pase.codificar(TOKEN, NOMBRE, SESION, FECHA))
                .doesNotContain("+").doesNotContain("/").doesNotContain("=");
    }

    @Test
    @DisplayName("sin token o sin base no se inventa una URL")
    void sinDatosNoHayUrl() {
        assertThat(Pase.url("https://crm.example.com", null, NOMBRE, SESION, FECHA)).isNull();
        assertThat(Pase.url("https://crm.example.com", "  ", NOMBRE, SESION, FECHA)).isNull();
        assertThat(Pase.url("", TOKEN, NOMBRE, SESION, FECHA)).isNull();
        assertThat(Pase.url(null, TOKEN, NOMBRE, SESION, FECHA)).isNull();
    }

    @Test
    @DisplayName("la URL lleva el pase en el fragmento y no duplica la barra")
    void laUrlSeMontaBien() {
        String url = Pase.url("https://crm.example.com/", TOKEN, NOMBRE, SESION, FECHA);

        assertThat(url).isEqualTo("https://crm.example.com/entrada#" + PASE_DEL_TYPESCRIPT);
        assertThat(url).doesNotContain("//entrada");
    }

    private static String decodificar(String pase) {
        return new String(Base64.getUrlDecoder().decode(pase), StandardCharsets.UTF_8);
    }
}
