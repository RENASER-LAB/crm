package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * El cifrado de los permisos de TikTok (specs/007, T013; research R4). La clave se genera en la propia
 * prueba y los permisos son inventados: nada de esto vale fuera de aquí.
 */
class CifradoDeTokensTest {

    private static final String ACCESO = "ACCESO-DE-PRUEBA-456";
    private static final String OPEN_ID = "open-id-de-prueba";

    private static String clave(int bytes) {
        byte[] clave = new byte[bytes];
        new SecureRandom().nextBytes(clave);
        return Base64.getEncoder().encodeToString(clave);
    }

    private final String claveBase64 = clave(32);
    private final CifradoDeTokens cifrado = new CifradoDeTokens(claveBase64);

    @Test
    @DisplayName("ida y vuelta: lo cifrado se descifra igual, y no se parece al valor")
    void idaYVuelta() {
        String guardado = cifrado.cifrar(ACCESO, OPEN_ID);

        assertThat(guardado).startsWith("v1:").doesNotContain(ACCESO).doesNotContain(OPEN_ID);
        assertThat(cifrado.descifrar(guardado, OPEN_ID)).isEqualTo(ACCESO);
        // Con otra instancia de la misma clave, también: así sobrevive a un reinicio.
        assertThat(new CifradoDeTokens(claveBase64).descifrar(guardado, OPEN_ID)).isEqualTo(ACCESO);
        assertThat(cifrado.descifrar(cifrado.cifrar("", OPEN_ID), OPEN_ID)).isEmpty();
        assertThat(cifrado.descifrar(cifrado.cifrar("ñandú · 🎵", OPEN_ID), OPEN_ID)).isEqualTo("ñandú · 🎵");
    }

    @Test
    @DisplayName("el IV es aleatorio: el mismo valor cifrado dos veces da textos distintos, de 12 bytes de IV")
    void ivDistinto() {
        String uno = cifrado.cifrar(ACCESO, OPEN_ID);
        String dos = cifrado.cifrar(ACCESO, OPEN_ID);

        assertThat(uno).isNotEqualTo(dos);
        byte[] bytesUno = Base64.getDecoder().decode(uno.substring(3));
        byte[] bytesDos = Base64.getDecoder().decode(dos.substring(3));
        assertThat(java.util.Arrays.copyOf(bytesUno, 12)).isNotEqualTo(java.util.Arrays.copyOf(bytesDos, 12));
        // IV (12) + el valor (20) + la etiqueta de 128 bits (16).
        assertThat(bytesUno).hasSize(12 + ACCESO.length() + 16);
    }

    @Test
    @DisplayName("con otra cuenta como AAD, otra clave o un byte tocado, falla sin enseñar el valor")
    void fallaSinElValor() {
        String guardado = cifrado.cifrar(ACCESO, OPEN_ID);

        assertThatThrownBy(() -> cifrado.descifrar(guardado, "otra-cuenta"))
                .as("otra AAD").isInstanceOf(CifradoDeTokens.Indescifrable.class);
        assertThatThrownBy(() -> new CifradoDeTokens(clave(32)).descifrar(guardado, OPEN_ID))
                .as("otra clave").isInstanceOf(CifradoDeTokens.Indescifrable.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(ACCESO).doesNotContain(guardado)
                        .doesNotContain(claveBase64));

        byte[] bytes = Base64.getDecoder().decode(guardado.substring(3));
        bytes[bytes.length - 1] ^= 1;
        String tocado = "v1:" + Base64.getEncoder().encodeToString(bytes);
        assertThatThrownBy(() -> cifrado.descifrar(tocado, OPEN_ID))
                .as("un byte tocado").isInstanceOf(CifradoDeTokens.Indescifrable.class);
    }

    @Test
    @DisplayName("lo que no tiene el formato v1 tampoco se descifra")
    void formato() {
        for (String malo : new String[] {null, "", ACCESO, "v2:AAAA", "v1:", "v1:no-es-base64!", "v1:AAAA"}) {
            assertThatThrownBy(() -> cifrado.descifrar(malo, OPEN_ID)).as(String.valueOf(malo))
                    .isInstanceOf(CifradoDeTokens.Indescifrable.class);
        }
    }

    @Test
    @DisplayName("una clave vacía, que no es base64 o que no son 32 bytes es un error de configuración sin la clave")
    void claveInvalida() {
        String corta = clave(16);
        for (String mala : new String[] {null, "", "  ", "no es base64 !!", corta, clave(31), clave(33)}) {
            assertThatThrownBy(() -> new CifradoDeTokens(mala)).as(String.valueOf(mala))
                    .isInstanceOf(CifradoDeTokens.ClaveInvalida.class)
                    .hasMessage("RENASER_REDES_TIKTOK_CLAVE_CIFRADO tiene que ser de 32 bytes en base64.");
        }
        assertThat(new CifradoDeTokens("  " + claveBase64 + "\n").descifrar(cifrado.cifrar(ACCESO, OPEN_ID), OPEN_ID))
                .as("los espacios del .env no cuentan").isEqualTo(ACCESO);
    }

    @Test
    @DisplayName("la clave temporal del modo fake cifra y descifra, pero otra temporal no la entiende")
    void temporal() {
        CifradoDeTokens temporal = CifradoDeTokens.temporal();
        String guardado = temporal.cifrar(ACCESO, OPEN_ID);

        assertThat(temporal.descifrar(guardado, OPEN_ID)).isEqualTo(ACCESO);
        assertThatThrownBy(() -> CifradoDeTokens.temporal().descifrar(guardado, OPEN_ID))
                .isInstanceOf(CifradoDeTokens.Indescifrable.class);
    }

    @Test
    @DisplayName("su texto no enseña la clave")
    void toStringSinClave() {
        assertThat(cifrado.toString()).doesNotContain(claveBase64).contains("AES-256-GCM");
    }
}
