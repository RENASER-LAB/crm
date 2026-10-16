package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CifradoTransito;

/**
 * El formato de la credencial que viaja del CRM al portero (specs/014): AES-GCM, nonce de 12 bytes, base64, sin
 * AAD. La MISMA prueba, con el MISMO vector, vive en el portero
 * ({@code conversation-service/tests/unit/test_portero_cifrado_cruzado.py}): si un lado cambia el formato, la
 * prueba del otro lado se rompe.
 */
class CifradoTransitoTest {

    /** {@code base64(b"k" * 32)}. */
    static final String CLAVE = "a2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2s=";
    static final String CLARO = "IGAA-token-de-prueba-ñ";
    /** Producido por el portero (Python, {@code cifrado.cifrar(CLAVE, CLARO, nonce=bytes(range(12)))}). */
    static final String VECTOR_DEL_PORTERO = "AAECAwQFBgcICQoLI5q1bymk6R4m9X7uAeh4Ko2L2AWxpS11a0JpcXzIfmBJVC7Nwujs";

    @Test
    @DisplayName("el CRM descifra lo que cifró el portero (vector fijo)")
    void descifraElVectorDelPortero() {
        assertThat(new CifradoTransito(CLAVE).descifrar(VECTOR_DEL_PORTERO)).isEqualTo(CLARO);
    }

    @Test
    @DisplayName("con el mismo nonce, el CRM produce exactamente los mismos bytes que el portero")
    void produceElMismoVector() {
        byte[] nonce = new byte[12];
        for (int i = 0; i < nonce.length; i++) nonce[i] = (byte) i;
        assertThat(new CifradoTransito(CLAVE).cifrar(CLARO, nonce)).isEqualTo(VECTOR_DEL_PORTERO);
    }

    @Test
    @DisplayName("el valor es base64 de nonce(12) + cifrado + etiqueta(16), sin prefijo")
    void forma() {
        String c = new CifradoTransito(CLAVE).cifrar(CLARO);
        byte[] crudo = Base64.getDecoder().decode(c);
        assertThat(crudo.length).isEqualTo(12 + CLARO.getBytes(StandardCharsets.UTF_8).length + 16);
        assertThat(c).doesNotContain(":");
        assertThat(new CifradoTransito(CLAVE).cifrar(CLARO)).isNotEqualTo(c); // nonce nuevo cada vez
    }

    @Test
    @DisplayName("una clave que no es base64 o de longitud rara se rechaza sin enseñarla")
    void clavesInvalidas() {
        assertThatThrownBy(() -> new CifradoTransito("no-es-base64!!")).hasMessageNotContaining("no-es-base64");
        assertThatThrownBy(() -> new CifradoTransito(Base64.getEncoder().encodeToString(new byte[10])))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("otra clave o un valor tocado no descifran, y el error no repite el valor")
    void noDescifra() {
        String c = new CifradoTransito(CLAVE).cifrar(CLARO);
        CifradoTransito otra = new CifradoTransito(Base64.getEncoder().encodeToString(new byte[32]));
        assertThatThrownBy(() -> otra.descifrar(c)).hasMessageNotContaining(c);
    }
}
