package com.renaser.crm.renaser_crm.redes.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;

/**
 * Los fallos de TikTok como {@code application/problem+json} (specs/007, T021; {@code ProblemaTiktok} del
 * contrato). Aquí, el manejador solo; las rutas lo prueban de punta a punta en {@code TiktokConexionIT} y
 * {@code TiktokResumenIT} (T027 y T039), como {@code FalloMeta} en {@code RedesAdminIT}.
 */
class ManejadorRedesTiktokTest {

    private final ManejadorRedes manejador = new ManejadorRedes();

    @Test
    @DisplayName("cada fallo con su estado HTTP y su código: 503, 409 o 502")
    void estadosYCodigos() {
        Map<FalloTiktok, Object[]> casos = Map.of(
                new FalloTiktok.SinApp(), new Object[] {HttpStatus.SERVICE_UNAVAILABLE, "SIN_APP"},
                new FalloTiktok.SinConexion(), new Object[] {HttpStatus.CONFLICT, "SIN_CONEXION"},
                new FalloTiktok.Reconectar("Hay que reconectar TikTok."), new Object[] {HttpStatus.CONFLICT, "RECONECTAR"},
                new FalloTiktok.NoDisponible("TikTok no respondió."), new Object[] {HttpStatus.BAD_GATEWAY, "TIKTOK_NO_DISPONIBLE"},
                new FalloTiktok.LimiteDeLlamadas("log"), new Object[] {HttpStatus.BAD_GATEWAY, "LIMITE_DE_LLAMADAS"});

        casos.forEach((fallo, esperado) -> {
            ResponseEntity<ProblemDetail> respuesta = manejador.falloTiktok(fallo);

            assertThat(respuesta.getStatusCode()).as(fallo.codigo()).isEqualTo(esperado[0]);
            assertThat(respuesta.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
            ProblemDetail problema = respuesta.getBody();
            assertThat(problema).isNotNull();
            assertThat(problema.getProperties()).containsEntry("codigo", esperado[1]);
            assertThat(problema.getDetail()).isEqualTo(fallo.getMessage());
            assertThat(problema.getTitle()).isNotBlank();
        });
    }

    @Test
    @DisplayName("ni el código ni el log_id de TikTok salen en la respuesta: se quedan en el registro")
    void sinLoTecnicoDeTiktok() {
        FalloTiktok.Reconectar fallo = new FalloTiktok.Reconectar("Hay que reconectar TikTok.", "access_token_invalid",
                "202610131200000A1B2C3D4E5F");

        ProblemDetail problema = manejador.falloTiktok(fallo).getBody();

        assertThat(problema).isNotNull();
        assertThat(problema.getProperties()).containsOnlyKeys("codigo");
        assertThat(String.valueOf(problema.getDetail()) + problema.getTitle())
                .doesNotContain("access_token_invalid").doesNotContain("202610131200000A1B2C3D4E5F");
    }
}
