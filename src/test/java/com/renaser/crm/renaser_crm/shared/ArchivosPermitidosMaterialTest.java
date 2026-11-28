package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 040, C-02: los tipos nuevos de la biblioteca (audio, video, PDF) y la firma del PDF; lo de siempre no cambia. */
class ArchivosPermitidosMaterialTest {

    private static final long MB = ArchivosPermitidos.MB;
    private static final byte[] PDF = "%PDF-1.7\n...".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};

    @Test
    @DisplayName("cada tipo acepta sus mimes y rechaza los de otro")
    void mimesPorTipo() {
        assertThat(ArchivosPermitidos.exigir("application/pdf", PDF, ArchivosPermitidos.PDFS, 100 * MB, "la ficha"))
                .isEqualTo("application/pdf");
        for (String audio : new String[] {"audio/ogg", "audio/mpeg", "audio/mp4", "audio/aac", "audio/amr"}) {
            assertThat(ArchivosPermitidos.exigir(audio, new byte[] {1, 2, 3}, ArchivosPermitidos.AUDIOS, 16 * MB, "el audio")).isEqualTo(audio);
        }
        for (String video : new String[] {"video/mp4", "video/3gpp"}) {
            assertThat(ArchivosPermitidos.exigir(video, new byte[] {1}, ArchivosPermitidos.VIDEOS, 16 * MB, "el video")).isEqualTo(video);
        }
        assertThatThrownBy(() -> ArchivosPermitidos.exigir("video/webm", new byte[] {1}, ArchivosPermitidos.VIDEOS, 16 * MB, "el video"))
                .isInstanceOf(RechazoConCodigoException.class).hasMessageContaining("formato");
        assertThatThrownBy(() -> ArchivosPermitidos.exigir("audio/wav", new byte[] {1}, ArchivosPermitidos.AUDIOS, 16 * MB, "el audio"))
                .isInstanceOf(RechazoConCodigoException.class);
    }

    @Test
    @DisplayName("un PDF sin la firma %PDF- se rechaza con archivo_invalido")
    void firmaDePdf() {
        assertThatThrownBy(() -> ArchivosPermitidos.exigir("application/pdf", "<html>".getBytes(StandardCharsets.US_ASCII),
                ArchivosPermitidos.PDFS, 100 * MB, "la ficha"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getCodigo()).isEqualTo("archivo_invalido");
                    assertThat(e.getEstado()).isEqualTo(400);
                });
    }

    @Test
    @DisplayName("el tope por tipo manda y la imagen sigue como antes")
    void topeYImagen() {
        assertThatThrownBy(() -> ArchivosPermitidos.exigir("audio/ogg", new byte[(int) (2 * MB + 1)], ArchivosPermitidos.AUDIOS, 2 * MB, "el audio"))
                .isInstanceOf(RechazoConCodigoException.class).hasMessageContaining("2 MB");
        assertThat(ArchivosPermitidos.exigir("image/png", PNG, ArchivosPermitidos.IMAGENES, 5 * MB, "el logo")).isEqualTo("image/png");
        assertThat(ArchivosPermitidos.IMAGENES).containsExactlyInAnyOrder("image/png", "image/jpeg");
    }
}
