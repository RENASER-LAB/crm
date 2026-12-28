package com.renaser.crm.renaser_crm.archivosdechat;

import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.bytes;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.jpeg;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.jpegGirado;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.mp4;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.ogg;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.ole;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.ooxml;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.pdf;
import static com.renaser.crm.renaser_crm.archivosdechat.ArchivosDePrueba.png;
import static com.renaser.crm.renaser_crm.archivosdechat.dominio.TipoDeArchivo.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos.NoValido;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.TipoDeArchivo;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Spec 053, AC-03: qué es un archivo lo dicen sus bytes. */
class InspectorDeArchivosTest {

    @TempDir Path carpeta;

    private InspectorDeArchivos.Resultado ver(byte[] contenido, TipoDeArchivo tipo, boolean voz) throws Exception {
        Path p = Files.write(carpeta.resolve("a"), contenido);
        return InspectorDeArchivos.comprobar(p, tipo, voz);
    }

    private void rechaza(String codigo, byte[] contenido, TipoDeArchivo tipo) {
        assertThatThrownBy(() -> ver(contenido, tipo, false)).isInstanceOfSatisfying(NoValido.class, e -> assertThat(e.codigo()).isEqualTo(codigo));
    }

    private static byte[] texto(String t) {
        return t.getBytes(StandardCharsets.UTF_8);
    }

    private static final Map<TipoDeArchivo, byte[]> BUENOS = Map.ofEntries(
            Map.entry(JPEG, jpeg(4000, 3000, 3)), Map.entry(PNG, png(800, 600, 8, 6)), Map.entry(MP4, mp4("mp42", "avc1", "mp4a")),
            Map.entry(TRES_GP, mp4("3gp4", "avc1", null)), Map.entry(OGG, ogg("OpusHead", 1)), Map.entry(MP3, texto("ID3\3 y lo demás")),
            Map.entry(M4A, mp4("M4A ", null, "mp4a")), Map.entry(AAC, bytes(0xff, 0xf1, 0x50, 0x80)), Map.entry(AMR, texto("#!AMR\n....")),
            Map.entry(WEBP, ArchivosDePrueba.webp(512, 512, 200)),
            Map.entry(PDF, pdf(200)), Map.entry(DOC, ole("WordDocument")), Map.entry(XLS, ole("Workbook")), Map.entry(PPT, ole("PowerPoint Document")),
            Map.entry(DOCX, ooxml("word/")), Map.entry(XLSX, ooxml("xl/")), Map.entry(PPTX, ooxml("ppt/")), Map.entry(TXT, texto("Hola, señora\r\n\tAdiós")));

    @Test
    @DisplayName("cada tipo que acepta WhatsApp pasa, y con el nombre de otro no")
    void cadaUnoEsLoQueEs() throws Exception {
        assertThat(BUENOS).containsOnlyKeys(TipoDeArchivo.values());
        for (TipoDeArchivo tipo : TipoDeArchivo.values()) {
            ver(BUENOS.get(tipo), tipo, false);
            for (TipoDeArchivo otro : TipoDeArchivo.values()) {
                // Un AMR es también texto sin bytes de control, y un ID3 corto: da igual cuál de los dos nombres lleve.
                if (otro == tipo || otro == TXT) continue;
                assertThatThrownBy(() -> ver(BUENOS.get(tipo), otro, false)).as(tipo + " como " + otro).isInstanceOf(NoValido.class);
            }
        }
    }

    @Test
    @DisplayName("un programa, una página o un SVG con nombre de foto o de PDF no pasan")
    void disfrazados() {
        for (byte[] malo : new byte[][] {texto("<html><script>alert(1)</script>"), texto("<svg onload=alert(1)>"), bytes('M', 'Z', 0x90, 0, 3, 0, 0, 0), bytes(),
                bytes(0xff)}) {
            for (TipoDeArchivo t : TipoDeArchivo.values()) {
                if (t != TXT) rechaza("contenido_distinto", malo, t);
            }
        }
        rechaza("contenido_distinto", bytes('M', 'Z', 0x90, 0, 3, 0, 0, 0), TXT);
    }

    @Test
    @DisplayName("una foto dice sus medidas; la que pasa de 4096 o no es de 8 bits se rechaza antes de mandarla")
    void medidasDeLaFoto() throws Exception {
        assertThat(ver(jpeg(4096, 3000, 3), JPEG, false)).isEqualTo(new InspectorDeArchivos.Resultado(4096, 3000));
        assertThat(ver(png(10, 20, 8, 2), PNG, false)).isEqualTo(new InspectorDeArchivos.Resultado(10, 20));
        rechaza("foto_muy_grande", jpeg(4097, 100, 3), JPEG);
        rechaza("foto_muy_grande", png(100, 5000, 8, 6), PNG);
        rechaza("foto_no_aceptada", png(100, 100, 16, 6), PNG);
        rechaza("foto_no_aceptada", jpeg(100, 100, 4), JPEG);
    }

    @Test
    @DisplayName("un video sin H.264, sin AAC o .MOV se rechaza con el motivo")
    void videos() throws Exception {
        rechaza("video_no_aceptado", mp4("mp42", "hvc1", "mp4a"), MP4);
        rechaza("video_no_aceptado", mp4("mp42", "avc1", "ac-3"), MP4);
        rechaza("video_no_aceptado", mp4("qt  ", "avc1", "mp4a"), MP4);
        rechaza("contenido_distinto", mp4("mp42", null, "mp4a"), MP4);
        ver(mp4("isom", "avc1", null), MP4, false);
    }

    @Test
    @DisplayName("una nota de voz es Opus de un canal; un OGG con Vorbis no sirve")
    void notasDeVoz() throws Exception {
        ver(ogg("OpusHead", 1), OGG, true);
        ver(ogg("OpusHead", 2), OGG, false);
        assertThatThrownBy(() -> ver(ogg("OpusHead", 2), OGG, true)).isInstanceOf(NoValido.class);
        rechaza("audio_no_aceptado", ogg("\1vorbis_", 1), OGG);
    }

    @Test
    @DisplayName("un MP4 con cajas que mienten sobre su tamaño no deja a nadie dando vueltas")
    void cajasMentirosas() {
        byte[] b = mp4("mp42", "avc1", "mp4a");
        for (int i = 24; i < b.length; i += 97) {
            byte[] roto = b.clone();
            for (int j = i; j < Math.min(i + 4, roto.length); j++) roto[j] = (byte) 0xff;
            try {
                ver(roto, MP4, false);
            } catch (Exception e) {
                assertThat(e).isInstanceOf(NoValido.class);
            }
        }
    }

    @Test
    @DisplayName("una foto vertical del celular se mide como se ve, y un EXIF roto no molesta")
    void orientacion() throws Exception {
        for (String orden : new String[] {"II", "MM"}) {
            for (int o = 1; o <= 8; o++) {
                var esperado = o < 5 ? new InspectorDeArchivos.Resultado(4000, 3000) : new InspectorDeArchivos.Resultado(3000, 4000);
                assertThat(ver(jpegGirado(4000, 3000, o, orden), JPEG, false)).as(orden + o).isEqualTo(esperado);
            }
        }
        // Ni un índice que apunta fuera ni un EXIF cortado cambian nada ni fallan.
        byte[] fuera = jpegGirado(4000, 3000, 6, "MM");
        fuera[2 + 4 + 6 + 4] = 0x7f;
        assertThat(ver(fuera, JPEG, false)).isEqualTo(new InspectorDeArchivos.Resultado(4000, 3000));
        byte[] muchos = jpegGirado(4000, 3000, 0, "MM");
        muchos[2 + 4 + 6 + 8] = (byte) 0xff;
        assertThat(ver(muchos, JPEG, false)).isEqualTo(new InspectorDeArchivos.Resultado(4000, 3000));
    }
}
