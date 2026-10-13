package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

/** La configuración de TikTok (specs/007, T010; data-model §7). Todos los valores son inventados. */
class TiktokPropertiesTest {

    private static final String CLIENTE = "CLIENTE-DE-PRUEBA";
    private static final String SECRETO = "SECRETO-DE-PRUEBA-123";
    private static final String VUELTA = "https://crm.prueba/api/redes/tiktok/callback";
    /** Generada en la propia prueba: ninguna clave de cifrado vive en el repositorio. */
    private static final String CLAVE_CIFRADO = claveAleatoria(32);

    private static String claveAleatoria(int bytes) {
        byte[] clave = new byte[bytes];
        new SecureRandom().nextBytes(clave);
        return Base64.getEncoder().encodeToString(clave);
    }

    private static TiktokProperties enlazar(Map<String, String> valores) {
        return new Binder(new MapConfigurationPropertySource(valores))
                .bindOrCreate("renaser.redes.tiktok", TiktokProperties.class);
    }

    /** La app completa; cada prueba quita o cambia un valor. */
    private static Map<String, String> appCompleta() {
        Map<String, String> valores = new HashMap<>();
        valores.put("renaser.redes.tiktok.modo", "tiktok");
        valores.put("renaser.redes.tiktok.client-key", CLIENTE);
        valores.put("renaser.redes.tiktok.client-secret", SECRETO);
        valores.put("renaser.redes.tiktok.redirect-uri", VUELTA);
        valores.put("renaser.redes.tiktok.clave-cifrado", CLAVE_CIFRADO);
        return valores;
    }

    private static TiktokProperties con(String propiedad, String valor) {
        Map<String, String> valores = appCompleta();
        valores.put("renaser.redes.tiktok." + propiedad, valor);
        return enlazar(valores);
    }

    @Test
    @DisplayName("sin nada configurado: apagado (nunca la cuenta ficticia en producción), la vuelta de producción, la foto a las 06:00 y 40 vídeos")
    void porDefecto() {
        TiktokProperties p = enlazar(Map.of());

        assertThat(p.modo()).isEqualTo("apagado");
        assertThat(p.esApagado()).isTrue();
        assertThat(p.esFalso()).isFalse();
        assertThat(p.esTiktok()).isFalse();
        assertThat(p.clientKey()).isEmpty();
        assertThat(p.clientSecret()).isEmpty();
        assertThat(p.claveCifrado()).isEmpty();
        assertThat(p.redirectUri()).isEqualTo("https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback");
        assertThat(p.rutaDeVuelta()).isEqualTo("/api/redes/tiktok/callback");
        assertThat(p.fotoCron()).isEqualTo("0 0 6-23 * * *");
        assertThat(p.videosMaximos()).isEqualTo(40);
        assertThat(p.connectTimeoutMs()).isEqualTo(3_000);
        assertThat(p.readTimeoutMs()).isEqualTo(10_000);
        assertThat(p.appLista()).isFalse();
    }

    /** El valor tal como está escrito en un YAML del classpath, sin resolver las variables. */
    private static Object enElYaml(String archivo) throws IOException {
        return new YamlPropertySourceLoader().load(archivo, new ClassPathResource(archivo)).stream()
                .map(fuente -> fuente.getProperty("renaser.redes.tiktok.modo"))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    @Test
    @DisplayName("application.yaml apaga TikTok por defecto; solo dev y el perfil de pruebas ponen fake")
    void modoEnLosYaml() throws IOException {
        assertThat(String.valueOf(enElYaml("application.yaml"))).isEqualTo("${RENASER_REDES_TIKTOK_MODO:apagado}");
        assertThat(String.valueOf(enElYaml("application-dev.yaml"))).isEqualTo("fake");
        assertThat(String.valueOf(enElYaml("application-test.yaml"))).isEqualTo("fake");
    }

    @Test
    @DisplayName("las variables vacías de compose valen lo mismo que no ponerlas")
    void vaciasComoAusentes() {
        TiktokProperties p = enlazar(Map.of(
                "renaser.redes.tiktok.modo", "",
                "renaser.redes.tiktok.redirect-uri", "  ",
                "renaser.redes.tiktok.foto-cron", ""));

        assertThat(p.modo()).as("un modo vacío de compose no enciende el falso").isEqualTo("apagado");
        assertThat(p.redirectUri()).isEqualTo(TiktokProperties.VUELTA_POR_DEFECTO);
        assertThat(p.fotoCron()).isEqualTo(TiktokProperties.FOTO_CRON_POR_DEFECTO);
    }

    @Test
    @DisplayName("enlaza los nombres de application.yaml y quita los espacios de los secretos")
    void enlaza() {
        Map<String, String> valores = appCompleta();
        valores.put("renaser.redes.tiktok.modo", " TikTok ");
        valores.put("renaser.redes.tiktok.client-secret", "  " + SECRETO + "\n");
        valores.put("renaser.redes.tiktok.foto-cron", "-");
        valores.put("renaser.redes.tiktok.videos-maximos", "20");
        valores.put("renaser.redes.tiktok.read-timeout-ms", "15000");
        TiktokProperties p = enlazar(valores);

        assertThat(p.esTiktok()).isTrue();
        assertThat(p.clientKey()).isEqualTo(CLIENTE);
        assertThat(p.clientSecret()).isEqualTo(SECRETO);
        assertThat(p.fotoCron()).isEqualTo("-");
        assertThat(p.videosMaximos()).isEqualTo(20);
        assertThat(p.readTimeoutMs()).isEqualTo(15_000);
        assertThat(p.appLista()).isTrue();
        assertThat(p.queFalta()).isEmpty();
    }

    @Test
    @DisplayName("apagado y fake se respetan, y un modo mal escrito cuenta como apagado: nunca enciende TikTok")
    void modos() {
        assertThat(enlazar(Map.of("renaser.redes.tiktok.modo", "apagado")).esApagado()).isTrue();
        assertThat(enlazar(Map.of("renaser.redes.tiktok.modo", "fake")).esFalso()).isTrue();

        TiktokProperties malEscrito = enlazar(Map.of("renaser.redes.tiktok.modo", "tik-tok"));
        assertThat(malEscrito.modo()).isEqualTo("apagado");
        assertThat(malEscrito.esTiktok()).isFalse();
        assertThat(malEscrito.esFalso()).isFalse();
    }

    @Test
    @DisplayName("la app exige los cuatro valores, y dice cuál falta sin enseñar ninguno")
    void appListaExigeLosCuatro() {
        assertThat(con("client-key", "").queFalta()).containsExactly("RENASER_REDES_TIKTOK_CLIENT_KEY vacía");
        assertThat(con("client-secret", "").queFalta()).containsExactly("RENASER_REDES_TIKTOK_CLIENT_SECRET vacía");
        assertThat(con("clave-cifrado", "").queFalta()).containsExactly("RENASER_REDES_TIKTOK_CLAVE_CIFRADO vacía");

        TiktokProperties sinNada = enlazar(Map.of("renaser.redes.tiktok.modo", "tiktok"));
        assertThat(sinNada.appLista()).isFalse();
        assertThat(sinNada.queFalta()).hasSize(3);
    }

    @Test
    @DisplayName("la clave de cifrado tiene que ser de 32 bytes en base64 (AES-256)")
    void claveDeCifrado() {
        assertThat(con("clave-cifrado", claveAleatoria(16)).queFalta())
                .containsExactly("RENASER_REDES_TIKTOK_CLAVE_CIFRADO no son 32 bytes en base64");
        assertThat(con("clave-cifrado", "esto no es base64 !!").claveCifradoValida()).isFalse();
        assertThat(con("clave-cifrado", CLAVE_CIFRADO).claveCifradoValida()).isTrue();
    }

    @Test
    @DisplayName("la dirección de vuelta: absoluta, https, sin ? ni # y de menos de 512 caracteres")
    void direccionDeVuelta() {
        assertThat(con("redirect-uri", "http://crm.prueba/api/redes/tiktok/callback").appLista()).isFalse();
        assertThat(con("redirect-uri", "/api/redes/tiktok/callback").appLista()).isFalse();
        assertThat(con("redirect-uri", VUELTA + "?a=1").appLista()).isFalse();
        assertThat(con("redirect-uri", VUELTA + "#x").appLista()).isFalse();
        assertThat(con("redirect-uri", "https://crm.prueba/" + "a".repeat(492)).redirectUri()).hasSize(511);
        assertThat(con("redirect-uri", "https://crm.prueba/" + "a".repeat(492)).appLista()).isTrue();
        assertThat(con("redirect-uri", "https://crm.prueba/" + "a".repeat(493)).appLista()).isFalse();
        assertThat(con("redirect-uri", "https://exa mple/x").appLista()).isFalse();

        assertThat(con("redirect-uri", "http://crm.prueba/x").queFalta())
                .containsExactly("RENASER_REDES_TIKTOK_REDIRECT_URI tiene que empezar por https://");
        assertThat(con("redirect-uri", VUELTA + "?a=1").queFalta())
                .containsExactly("RENASER_REDES_TIKTOK_REDIRECT_URI no puede llevar ? ni #");
    }

    @Test
    @DisplayName("la ruta que atiende el CRM sale de la dirección de vuelta: otro dominio no cambia el código")
    void rutaDeVuelta() {
        assertThat(con("redirect-uri", "https://otro.prueba/api/redes/tiktok/callback").rutaDeVuelta())
                .isEqualTo("/api/redes/tiktok/callback");
        assertThat(con("redirect-uri", "https://otro.prueba/otra/vuelta").rutaDeVuelta()).isEqualTo("/otra/vuelta");
    }

    @Test
    @DisplayName("T028: la ruta para el @GetMapping de la vuelta, nunca la raíz; y una dirección sin ruta no vale")
    void rutaParaLaVuelta() {
        assertThat(TiktokProperties.rutaDe(null)).isEqualTo("/api/redes/tiktok/callback");
        assertThat(TiktokProperties.rutaDe("  ")).isEqualTo("/api/redes/tiktok/callback");
        assertThat(TiktokProperties.rutaDe("https://otro.prueba/otra/vuelta")).isEqualTo("/otra/vuelta");
        assertThat(TiktokProperties.rutaDe("https://otro.prueba/")).isEqualTo("/api/redes/tiktok/callback");
        assertThat(TiktokProperties.rutaDe("https://otro.prueba")).isEqualTo("/api/redes/tiktok/callback");

        assertThat(con("redirect-uri", "https://otro.prueba/").queFalta())
                .containsExactly("RENASER_REDES_TIKTOK_REDIRECT_URI no tiene ruta (p. ej. /api/redes/tiktok/callback)");
    }

    @Test
    @DisplayName("ni la clave de cliente, ni el secreto, ni la clave de cifrado salen en el texto (FR-003)")
    void toStringSinSecretos() {
        TiktokProperties p = enlazar(appCompleta());

        assertThat(p.toString()).doesNotContain(CLIENTE).doesNotContain(SECRETO).doesNotContain(CLAVE_CIFRADO)
                .contains("***").contains("modo=tiktok");
        assertThat(String.join(" ", p.queFalta())).doesNotContain(CLIENTE).doesNotContain(SECRETO);
        assertThat(enlazar(Map.of()).toString()).contains("clientSecret=(vacía)");
    }
}
