package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVuelta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;

/**
 * La dirección de vuelta pública de TikTok, {@code GET /api/redes/tiktok/callback} (specs/007, T028, research
 * R2): siempre 302 a la consola con {@code Cache-Control: no-store} y {@code Referrer-Policy: no-referrer}, sin el
 * código en el {@code Location} ni en los registros, y solo con un {@code state} que el CRM creó, una vez y en
 * 10 minutos. Y que el Caddyfile no la pone detrás del {@code basic_auth}.
 */
@ExtendWith(OutputCaptureExtension.class)
class TiktokVueltaIT extends PruebaDeIntegracion {

    private static final String VUELTA = "/api/redes/tiktok/callback";
    private static final String CONSOLA = "/redes?red=tiktok&tiktok=";

    @Autowired
    private ImplementacionTiktok implementacion;

    @Autowired
    private EstadosDeVuelta estados;

    @Autowired
    private TiktokConexionRepository conexiones;

    @Autowired
    private TiktokFotoCuentaRepository fotos;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        ((TiktokFalso) implementacion).simular(Fallo.NINGUNO);
        ReflectionTestUtils.setField(estados, "reloj", reloj);
    }

    /** La URL a la que la consola manda al navegador (la del falso es la propia vuelta). */
    private String urlDeConectar(String staff) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/redes/tiktok/conexion").contentType(MediaType.APPLICATION_JSON)
                .content("{\"staffUsuario\":\"" + staff + "\"}")).andExpect(status().isOk()).andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.urlAutorizacion");
    }

    private ResultActions volver(String url) throws Exception {
        return mvc.perform(get(URI.create(url)));
    }

    private static void a(ResultActions vuelta, String resultado) throws Exception {
        vuelta.andExpect(status().isFound())
                .andExpect(header().string("Location", CONSOLA + resultado))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    private void sinSecretos(CapturedOutput salida, String state) {
        assertThat(salida.getAll()).doesNotContain(TiktokFalso.CODIGO).doesNotContain(state)
                .doesNotContain("ACCESO-FALSO").doesNotContain("RENOVACION-FALSA").doesNotContain(TiktokFalso.OPEN_ID);
    }

    @Test
    @DisplayName("un state válido: conectada, auditada con quién, la foto del día tomada, y ni código ni permisos en ningún sitio")
    void stateValido(CapturedOutput salida) throws Exception {
        String url = urlDeConectar("Ana");
        String state = TiktokDePrueba.stateDe(url);

        MvcResult r = volver(url).andReturn();
        a(volver(url), "enlace-caducado");

        assertThat(r.getResponse().getStatus()).isEqualTo(302);
        assertThat(r.getResponse().getHeader("Location")).isEqualTo(CONSOLA + "conectada")
                .doesNotContain(TiktokFalso.CODIGO).doesNotContain(state);
        assertThat(r.getResponse().getContentAsString()).isEmpty();
        assertThat(conexiones.findByVigenteTrue()).isPresent();
        assertThat(jdbc.sql("select actor from crm.auditoria where accion = :a").param("a", Acciones.TIKTOK_CONECTADA)
                .query(String.class).list()).containsExactly("consola:Ana");
        LocalDate hoy = LocalDate.now(reloj.withZone(ZoneId.of("America/Lima")));
        assertThat(fotos.existsByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy)).as("T036: la foto al conectar").isTrue();
        sinSecretos(salida, state);
    }

    @Test
    @DisplayName("un state inventado, sin state o sin nada: enlace-caducado y nada se guarda")
    void stateInventado(CapturedOutput salida) throws Exception {
        a(volver(VUELTA + "?code=" + TiktokFalso.CODIGO + "&state=inventado"), "enlace-caducado");
        a(volver(VUELTA + "?code=" + TiktokFalso.CODIGO), "enlace-caducado");
        a(volver(VUELTA), "enlace-caducado");

        assertThat(conexiones.count()).isZero();
        sinSecretos(salida, "inventado");
    }

    @Test
    @DisplayName("un state ya usado: enlace-caducado")
    void stateUsado() throws Exception {
        String url = urlDeConectar("Ana");
        a(volver(url), "conectada");
        a(volver(url), "enlace-caducado");
    }

    @Test
    @DisplayName("un state de hace más de 10 minutos: enlace-caducado y nada se guarda")
    void stateCaducado() throws Exception {
        String url = urlDeConectar("Ana");
        ReflectionTestUtils.setField(estados, "reloj", Clock.offset(reloj, Duration.ofMinutes(10).plusSeconds(1)));

        a(volver(url), "enlace-caducado");

        assertThat(conexiones.count()).isZero();
    }

    @Test
    @DisplayName("la persona cancela en TikTok (error=access_denied): cancelada, sin registrar error_description")
    void cancelada(CapturedOutput salida) throws Exception {
        String state = TiktokDePrueba.stateDe(urlDeConectar("Ana"));

        a(volver(VUELTA + "?state=" + state + "&error=access_denied&error_description=Texto%20de%20TikTok%20raro"),
                "cancelada");

        assertThat(conexiones.count()).isZero();
        assertThat(salida.getAll()).doesNotContain("Texto de TikTok raro");
    }

    @Test
    @DisplayName("faltan permisos en la vuelta o en el canje: faltan-permisos y nada se guarda")
    void faltanPermisos() throws Exception {
        String state = TiktokDePrueba.stateDe(urlDeConectar("Ana"));
        a(volver(VUELTA + "?code=" + TiktokFalso.CODIGO + "&state=" + state + "&scopes=user.info.basic,video.list"),
                "faltan-permisos");

        ((TiktokFalso) implementacion).simular(Fallo.FALTAN_PERMISOS);
        a(volver(urlDeConectar("Ana")), "faltan-permisos");

        assertThat(conexiones.count()).isZero();
    }

    @Test
    @DisplayName("TikTok caído al canjear: no-disponible; un código que no vale: fallo")
    void tiktokCaidoOCodigoMalo() throws Exception {
        String url = urlDeConectar("Ana");
        ((TiktokFalso) implementacion).simular(Fallo.CAIDO);
        a(volver(url), "no-disponible");

        ((TiktokFalso) implementacion).simular(Fallo.NINGUNO);
        String state = TiktokDePrueba.stateDe(urlDeConectar("Ana"));
        a(volver(VUELTA + "?code=OTRO-CODIGO&state=" + state), "fallo");
        assertThat(conexiones.count()).isZero();
    }

    @Test
    @DisplayName("la vuelta es pública en Caddy: el basic_auth de deploy/crm.caddy no cubre /api/redes/tiktok/callback")
    void publicaEnCaddy() throws IOException {
        // Desde new-chatbot (PR #7) las reglas del CRM viven en deploy/crm.caddy, que importan Caddyfile y
        // Caddyfile.chatbot; el bloque @bot de este último solo toma /v1/* y /health/*, y desde la spec 011 no hay
        // bloque aparte para la bandeja: la consola entra por /api/bandeja*, que sí va en @interno.
        List<String> lineas = new java.util.ArrayList<>(Files.readAllLines(Path.of("deploy", "crm.caddy")));
        lineas.addAll(Files.readAllLines(Path.of("deploy", "Caddyfile")));
        // El matcher puede ir en una línea («@interno path …») o en bloque («@interno {» … «path …» … «}»).
        List<String> protegidas = new java.util.ArrayList<>();
        boolean enBloque = false;
        for (String linea : lineas.stream().map(String::strip).toList()) {
            if (linea.startsWith("@interno path ")) {
                protegidas.addAll(Arrays.asList(linea.substring("@interno path ".length()).split("\\s+")));
            } else if (linea.equals("@interno {")) {
                enBloque = true;
            } else if (enBloque && linea.equals("}")) {
                enBloque = false;
            } else if (enBloque && linea.startsWith("path ")) {
                protegidas.addAll(Arrays.asList(linea.substring("path ".length()).split("\\s+")));
            }
        }

        assertThat(protegidas).as("el matcher del basic_auth").contains("/api/admin*");
        assertThat(protegidas).noneMatch(ruta -> cubre(ruta, VUELTA))
                .anyMatch(ruta -> cubre(ruta, "/api/admin/redes/tiktok/conexion"));
    }

    /** El matcher {@code path} de Caddy: exacto, con {@code *} como comodín. */
    private static boolean cubre(String patron, String ruta) {
        String regex = Arrays.stream(patron.split("\\*", -1)).map(Pattern::quote)
                .reduce((x, y) -> x + ".*" + y).orElse("");
        return ruta.matches(regex);
    }
}
