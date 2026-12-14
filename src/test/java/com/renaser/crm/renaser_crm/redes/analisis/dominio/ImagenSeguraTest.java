package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Las dos reglas puras de la descarga de imágenes (plan «IA»): a dónde se va y qué se acepta. */
class ImagenSeguraTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://scontent.fbcdn.net/v/t51/imagen.jpg?_nc_cat=1&oh=abc",
            "https://scontent-lim1-1.xx.fbcdn.net/v/imagen.jpg",
            "https://scontent.cdninstagram.com/v/imagen.webp",
            "https://SCONTENT.CDNINSTAGRAM.COM:443/v/imagen.png",
            "https://instagram.flim1-1.fna.fbcdn.net/x.jpg"})
    @DisplayName("se puede ir a un subdominio de los CDN de Meta, por HTTPS")
    void permitidas(String url) {
        assertThat(UrlDeImagenPermitida.vale(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://scontent.fbcdn.net/imagen.jpg",
            "https://fbcdn.net/imagen.jpg",
            "https://malafbcdn.net/imagen.jpg",
            "https://scontent.fbcdn.net.malo.com/imagen.jpg",
            "https://scontent.fbcdn.net@malo.com/imagen.jpg",
            "https://usuario:clave@scontent.fbcdn.net/imagen.jpg",
            "https://scontent.fbcdn.net:8443/imagen.jpg",
            "https://127.0.0.1/imagen.jpg",
            "https://localhost/imagen.jpg",
            "https://169.254.169.254/latest/meta-data",
            "https://www.facebook.com/imagen.jpg",
            "ftp://scontent.fbcdn.net/imagen.jpg",
            "file:///etc/passwd",
            "//scontent.fbcdn.net/imagen.jpg",
            "no es una url",
            "   "})
    @DisplayName("todo lo demás se rechaza: otro host, otro puerto, usuario en la URL, IP, HTTP o esquemas raros")
    void rechazadas(String url) {
        assertThat(UrlDeImagenPermitida.vale(url)).isFalse();
    }

    @Test
    @DisplayName("una dirección nula o demasiado larga se rechaza")
    void nulaOLarga() {
        assertThat(UrlDeImagenPermitida.vale(null)).isFalse();
        assertThat(UrlDeImagenPermitida.vale("https://scontent.fbcdn.net/" + "a".repeat(5_000))).isFalse();
    }

    @Test
    @DisplayName("JPEG, PNG y WebP se reconocen por sus bytes")
    void formatosPorBytes() {
        assertThat(FormatoDeImagen.detectar(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10})).contains("image/jpeg");
        assertThat(FormatoDeImagen.detectar(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0})).contains("image/png");
        byte[] webp = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        assertThat(FormatoDeImagen.detectar(webp)).contains("image/webp");
    }

    @Test
    @DisplayName("lo que no es una imagen se rechaza, aunque diga serlo: HTML, SVG, GIF, vacío, corto o nulo")
    void noImagenes() {
        assertThat(FormatoDeImagen.detectar("<html><body>hola</body></html>".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(FormatoDeImagen.detectar("<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(FormatoDeImagen.detectar("GIF89a....".getBytes(StandardCharsets.ISO_8859_1))).isEmpty();
        assertThat(FormatoDeImagen.detectar(new byte[0])).isEmpty();
        assertThat(FormatoDeImagen.detectar(new byte[] {(byte) 0xFF, (byte) 0xD8})).isEmpty();
        assertThat(FormatoDeImagen.detectar("RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1))).isEmpty();
        assertThat(FormatoDeImagen.detectar(null)).isEmpty();
    }
}
