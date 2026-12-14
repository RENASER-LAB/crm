package com.renaser.crm.renaser_crm.redes;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.DescargadorHttps;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ClienteConexionMeta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ClientePortero;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteTiktok;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

/**
 * El CRM solo lee de Meta (specs/008, research R1; FR-024). La clave nueva del usuario del sistema
 * también puede publicar, así que la protección no depende de la clave sino del código, y esta regla la
 * vigila en cada {@code ./mvnw verify}:
 * <ul>
 *   <li>en {@code redes}, solo {@link ClienteGraphMeta} toca un cliente HTTP ({@code RestClient},
 *       {@code RestTemplate}, {@code WebClient}, {@code java.net.http}, {@code HttpURLConnection} o las
 *       fábricas de {@code org.springframework.http.client});</li>
 *   <li>{@link ClienteGraphMeta} no llama a {@code post}, {@code put}, {@code patch}, {@code delete} ni
 *       {@code method}, ni a las variantes de escritura de {@code RestTemplate}.</li>
 *   <li>(specs/014) {@link ClienteConexionMeta} es la <b>única</b> clase de {@code redes} que escribe en Meta, y solo
 *       con {@code POST} desde {@code canjearInstagram} (código a clave corta) y {@code suscribirWebhooks}; nunca
 *       PUT, PATCH ni DELETE. {@link ClientePortero} habla con el portero propio (no con Meta), así que queda
 *       fuera de la regla de «solo un cliente»: su base sale de la configuración del portero.</li>
 *   <li>(specs/050) {@link DescargadorHttps} es la <b>única</b> clase de {@code redes} que descarga imágenes de los CDN de Meta, con
 *       {@code java.net.http} y solo con GET; no puede usar ningún otro cliente (ni el de Spring) y no habla con Meta Graph.</li>
 * </ul>
 *
 * <p>«Tocar» es llamar a un método o a un constructor, o leer un campo: el constructor de la 006 de
 * {@code LectorInstagramMeta} recibe un {@code RestClient} solo para pasárselo a {@link ClienteGraphMeta},
 * y eso no cuenta. Con ArchUnit, que llega en el classpath de pruebas por {@code spring-modulith-core}.
 */
class SoloLecturaMetaTest {

    private static final Set<String> ESCRITURAS = Set.of("post", "put", "patch", "delete", "method",
            "postForObject", "postForEntity", "postForLocation", "patchForObject", "exchange", "execute");

    /** {@code exchange} de RestClient es la lectura de la respuesta de un GET; el de RestTemplate lleva el método. */
    private static final String REST_CLIENT = "org.springframework.web.client.RestClient";

    private static boolean esClienteHttp(String clase) {
        return esDe(clase, REST_CLIENT)
                || esDe(clase, "org.springframework.web.client.RestTemplate")
                || esDe(clase, "org.springframework.web.reactive.function.client.WebClient")
                || clase.startsWith("java.net.http.")
                || esDe(clase, "java.net.HttpURLConnection")
                || esDe(clase, "javax.net.ssl.HttpsURLConnection")
                || clase.startsWith("org.springframework.http.client.");
    }

    /** La clase o una de sus anidadas ({@code RestClient$RequestHeadersUriSpec}), no {@code RestClientException}. */
    private static boolean esDe(String clase, String tipo) {
        return clase.equals(tipo) || clase.startsWith(tipo + "$");
    }

    private static final DescribedPredicate<JavaMethodCall> UNA_ESCRITURA = DescribedPredicate.describe(
            "una escritura HTTP (post, put, patch, delete, method…)", llamada -> {
                String duena = llamada.getTargetOwner().getName();
                String nombre = llamada.getName();
                if (!esClienteHttp(duena) || !ESCRITURAS.contains(nombre)) return false;
                // RestClient.exchange() lee la respuesta del GET que ya se armó: no escribe.
                return !(esDe(duena, REST_CLIENT) && nombre.equals("exchange"));
            });

    /**
     * En {@code redes}, nadie más que {@code permitida} toca un cliente HTTP. {@code otrasRedes} son los clientes
     * de otras redes, que vigila su propia regla: {@code ClienteTiktok} (specs/007, T055).
     */
    static ArchRule soloUnClienteHttp(String permitida, String... otrasRedes) {
        return noClasses().that().resideInAPackage("..redes..").and().doNotHaveFullyQualifiedName(permitida)
                .and(DescribedPredicate.describe("no son el cliente de otra red",
                        clase -> !java.util.Set.of(otrasRedes).contains(clase.getName())))
                .should().accessTargetWhere(DescribedPredicate.describe("un cliente HTTP",
                        acceso -> esClienteHttp(acceso.getTargetOwner().getName())))
                .because("solo ClienteGraphMeta habla con Meta (research R1 y R3)");
    }

    /** {@code clase} solo pide con GET. */
    static ArchRule soloGet(String clase) {
        return noClasses().that().haveFullyQualifiedName(clase).should().callMethodWhere(UNA_ESCRITURA)
                .because("el CRM solo lee de Meta (FR-024)");
    }

    private static final JavaClasses REDES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.renaser.crm.renaser_crm.redes");

    @Test
    @DisplayName("en redes, solo ClienteGraphMeta toca un cliente HTTP")
    void unSoloCliente() {
        soloUnClienteHttp(ClienteGraphMeta.class.getName(), ClienteTiktok.class.getName(), ClienteConexionMeta.class.getName(),
                ClientePortero.class.getName(), DescargadorHttps.class.getName()).check(REDES);
    }

    /** Las escrituras de {@code java.net.http.HttpRequest.Builder}, que van en mayúsculas y no están en {@link #ESCRITURAS}. */
    private static final Set<String> ESCRITURAS_DE_HTTP_CLIENT = Set.of("POST", "PUT", "DELETE", "method");

    /**
     * {@code clase} (el descargador de imágenes) solo usa {@code java.net.http}, y solo para GET: ni los clientes de Spring ni
     * una escritura de {@code HttpRequest.Builder}.
     */
    static ArchRule descargadorSoloGet(String clase) {
        return noClasses().that().haveFullyQualifiedName(clase).should().accessTargetWhere(DescribedPredicate.describe(
                "un cliente de Spring o una escritura de java.net.http (POST, PUT, DELETE, method)", acceso -> {
                    String duena = acceso.getTargetOwner().getName();
                    if (esDe(duena, REST_CLIENT) || esDe(duena, "org.springframework.web.client.RestTemplate")
                            || esDe(duena, "org.springframework.web.reactive.function.client.WebClient")
                            || duena.startsWith("org.springframework.http.client.")) {
                        return true;
                    }
                    return duena.equals("java.net.http.HttpRequest$Builder") && ESCRITURAS_DE_HTTP_CLIENT.contains(acceso.getName());
                })).because("el descargador solo lee imágenes de los CDN de Meta, con GET (spec 050)");
    }

    @Test
    @DisplayName("el descargador de imágenes solo usa java.net.http y solo con GET")
    void descargadorSoloLee() {
        descargadorSoloGet(DescargadorHttps.class.getName()).check(REDES);
    }

    @Test
    @DisplayName("la regla del descargador muerde: un POST por java.net.http, o un RestClient, no pasan")
    void laReglaDelDescargadorMuerde() {
        JavaClasses malas = new ClassFileImporter().importClasses(DescargadorQuePublica.class, LectorQuePublica.class);

        assertThatThrownBy(() -> descargadorSoloGet(DescargadorQuePublica.class.getName()).check(malas))
                .isInstanceOf(AssertionError.class).hasMessageContaining("POST");
        assertThatThrownBy(() -> descargadorSoloGet(LectorQuePublica.class.getName()).check(malas))
                .isInstanceOf(AssertionError.class);
    }

    /** Un «descargador» que escribe. */
    static class DescargadorQuePublica {
        Object subir(HttpClient cliente) throws Exception {
            return cliente.send(HttpRequest.newBuilder(URI.create("https://scontent.fbcdn.net/x"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
        }
    }

    @Test
    @DisplayName("ClienteGraphMeta solo hace GET")
    void soloGetEnElCliente() {
        soloGet(ClienteGraphMeta.class.getName()).check(REDES);
    }

    private static final Set<String> SOLO_ESTOS_ESCRIBEN = Set.of("suscribirWebhooks");
    private static final Set<String> NUNCA = Set.of("put", "patch", "delete", "method", "putForObject", "patchForObject");

    /** {@code clase} escribe en Meta solo con POST y solo desde {@code SOLO_ESTOS_ESCRIBEN}. */
    static ArchRule soloPostDeLaConexion(String clase) {
        return noClasses().that().haveFullyQualifiedName(clase).should().callMethodWhere(DescribedPredicate.describe(
                "un PUT, PATCH, DELETE o method, o un POST fuera de suscribirWebhooks", llamada -> {
                    if (!esClienteHttp(llamada.getTargetOwner().getName())) return false;
                    String nombre = llamada.getName();
                    if (NUNCA.contains(nombre)) return true;
                    return nombre.equals("post") && !SOLO_ESTOS_ESCRIBEN.contains(llamada.getOrigin().getName());
                })).because("ClienteConexionMeta es la única clase que escribe en Meta, y solo para suscribir la app a una Página");
    }

    @Test
    @DisplayName("ClienteConexionMeta solo escribe con POST para suscribir la app a la Página (suscribirWebhooks)")
    void soloElPostDeLaConexion() {
        soloPostDeLaConexion(ClienteConexionMeta.class.getName()).check(REDES);
    }

    @Test
    @DisplayName("la regla del POST muerde: un POST fuera de la conexión no pasa")
    void laReglaDelPostMuerde() {
        JavaClasses publican = new ClassFileImporter().importClasses(LectorQuePublica.class);

        assertThatThrownBy(() -> soloPostDeLaConexion(LectorQuePublica.class.getName()).check(publican))
                .isInstanceOf(AssertionError.class).hasMessageContaining("post");
    }

    @Test
    @DisplayName("la regla de verdad muerde: una clase de redes que publica con RestClient o con java.net.http no pasa")
    void laReglaFalla() {
        JavaClasses publican = new ClassFileImporter().importClasses(LectorQuePublica.class, LectorQueUsaHttpClient.class);

        assertThatThrownBy(() -> soloUnClienteHttp(ClienteGraphMeta.class.getName()).check(publican))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(LectorQuePublica.class.getSimpleName())
                .hasMessageContaining(LectorQueUsaHttpClient.class.getSimpleName());
        assertThatThrownBy(() -> soloGet(LectorQuePublica.class.getName()).check(publican))
                .isInstanceOf(AssertionError.class).hasMessageContaining("post");
    }

    @Test
    @DisplayName("y deja pasar a quien solo lee con GET")
    void laReglaDejaLeer() {
        JavaClasses lee = new ClassFileImporter().importClasses(LectorQueLee.class, TraductorSinHttp.class);

        assertThatCode(() -> soloGet(LectorQueLee.class.getName()).check(lee)).doesNotThrowAnyException();
        assertThatCode(() -> soloUnClienteHttp(LectorQueLee.class.getName()).check(lee)).doesNotThrowAnyException();
    }

    // ------------------------------------------------------------------ clases de prueba (nunca se usan)

    /** Lo que la regla tiene que parar: un POST a Meta desde redes. */
    static class LectorQuePublica {
        void publicar(RestClient meta) {
            meta.post().uri("https://graph.prueba/v26.0/P1/feed").retrieve();
        }
    }

    /** Otro cliente HTTP, saltándose ClienteGraphMeta. */
    static class LectorQueUsaHttpClient {
        Object leer(HttpClient cliente) throws Exception {
            return cliente.send(HttpRequest.newBuilder(URI.create("https://graph.prueba")).build(),
                    HttpResponse.BodyHandlers.discarding());
        }
    }

    /** Una clase de redes que no habla con nadie. */
    static class TraductorSinHttp {
        String traducir(String tipo) {
            return "REELS".equals(tipo) ? "REEL" : "POST";
        }
    }

    /** Lo que sí vale: un GET. */
    static class LectorQueLee {
        Object leer(RestClient meta) {
            return meta.get().uri("https://graph.prueba/v26.0/me").retrieve();
        }
    }
}
