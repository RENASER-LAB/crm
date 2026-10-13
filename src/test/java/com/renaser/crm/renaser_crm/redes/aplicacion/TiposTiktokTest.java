package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;

/** Los tipos y los fallos de TikTok (specs/007, T014; data-model §6). Los permisos son inventados. */
class TiposTiktokTest {

    private static final String ACCESO = "ACCESO-DE-PRUEBA-456";
    private static final String RENOVACION = "RENOVACION-DE-PRUEBA-789";
    private static final String OPEN_ID = "open-id-de-prueba";

    @Test
    @DisplayName("los cuatro permisos que pide el CRM, y ninguno que escriba")
    void permisos() {
        assertThat(AutorizacionTiktok.PERMISOS)
                .containsExactly("user.info.basic", "user.info.profile", "user.info.stats", "video.list")
                .noneMatch(p -> p.contains("publish") || p.contains("upload") || p.contains("comment"));
    }

    @Test
    @DisplayName("los permisos de la cuenta no salen en su texto, ni la cuenta (SC-004)")
    void tokensSinSecretos() {
        TokensTiktok tokens = new TokensTiktok(OPEN_ID, AutorizacionTiktok.PERMISOS, ACCESO, Instant.EPOCH, RENOVACION,
                Instant.EPOCH);

        assertThat(tokens.toString()).doesNotContain(ACCESO).doesNotContain(RENOVACION).doesNotContain(OPEN_ID)
                .contains("acceso=***").contains("video.list");
    }

    @Test
    @DisplayName("dice qué permisos faltan, en el orden de los pedidos")
    void faltan() {
        TokensTiktok soloBasico = new TokensTiktok(OPEN_ID, List.of("user.info.basic", "user.info.stats"), ACCESO, null,
                RENOVACION, null);

        assertThat(soloBasico.faltan(AutorizacionTiktok.PERMISOS)).containsExactly("user.info.profile", "video.list");
        assertThat(new TokensTiktok(OPEN_ID, null, ACCESO, null, RENOVACION, null).permisos()).isEmpty();
    }

    @Test
    @DisplayName("una página de vídeos es una copia inmutable de la lista")
    void pagina() {
        List<TiposTiktok.VideoTiktok> lista = new ArrayList<>();
        PaginaVideos pagina = new PaginaVideos(lista, 1L, true);
        lista.add(null);

        assertThat(pagina.videos()).isEmpty();
        assertThat(new PaginaVideos(null, null, false).videos()).isEmpty();
    }

    @Test
    @DisplayName("cada fallo tiene el código del contrato, y lo técnico de TikTok va aparte del mensaje")
    void fallos() {
        assertThat(new FalloTiktok.SinApp().codigo()).isEqualTo("SIN_APP");
        assertThat(new FalloTiktok.SinConexion().codigo()).isEqualTo("SIN_CONEXION");
        assertThat(new FalloTiktok.Reconectar("Hay que reconectar.").codigo()).isEqualTo("RECONECTAR");
        assertThat(new FalloTiktok.NoDisponible("TikTok no respondió.").codigo()).isEqualTo("TIKTOK_NO_DISPONIBLE");
        assertThat(new FalloTiktok.LimiteDeLlamadas("log-1").codigo()).isEqualTo("LIMITE_DE_LLAMADAS");

        FalloTiktok.Reconectar reconectar = new FalloTiktok.Reconectar("Hay que reconectar.", "access_token_invalid",
                "log-2");
        assertThat(reconectar.codigoTiktok()).isEqualTo("access_token_invalid");
        assertThat(reconectar.logId()).isEqualTo("log-2");
        assertThat(reconectar.getMessage()).isEqualTo("Hay que reconectar.");
        assertThat(new FalloTiktok.LimiteDeLlamadas("log-3").codigoTiktok()).isEqualTo("rate_limit_exceeded");
    }
}
