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

import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteTiktok;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Solo {@link ClienteTiktok} habla HTTP con TikTok (specs/007, T016; research R1, FR-017), y esta regla lo
 * vigila en cada {@code ./mvnw verify}:
 * <ul>
 *   <li>en {@code redes}, nadie más toca un cliente HTTP ({@code RestClient}, {@code RestTemplate},
 *       {@code WebClient}, {@code java.net.http}, {@code HttpURLConnection} o las fábricas de
 *       {@code org.springframework.http.client}). Se permite además {@link ClienteGraphMeta}, el cliente de
 *       Meta de la 008, que vigila su propia regla ({@code SoloLecturaMetaTest}); esa regla deja pasar a
 *       {@link ClienteTiktok} (T055, al fusionar la 008 el 13/10);</li>
 *   <li>{@link ClienteTiktok} no llama a {@code put}, {@code patch}, {@code delete} ni {@code method}: solo
 *       GET y POST, los de sus cinco destinos. Que esos POST sean solo los de la lista cerrada lo
 *       comprueba {@code ClienteTiktokTest} con un TikTok simulado.</li>
 * </ul>
 *
 * <p>«Tocar» es llamar a un método o a un constructor, o leer un campo, como en la regla de la 008. Con
 * ArchUnit, que llega en el classpath de pruebas por {@code spring-modulith-core}.
 */
class SoloLecturaTiktokTest {

    /** Lo que {@link ClienteTiktok} no puede pedir: ni PUT, ni PATCH, ni DELETE, ni un método a elegir. */
    private static final Set<String> PROHIBIDAS = Set.of("put", "patch", "delete", "method", "postForObject",
            "postForEntity", "postForLocation", "patchForObject", "execute");

    private static boolean esClienteHttp(String clase) {
        return esDe(clase, "org.springframework.web.client.RestClient")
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

    /** En {@code redes}, nadie fuera de {@code permitidas} toca un cliente HTTP. */
    static ArchRule soloEstosClientesHttp(String... permitidas) {
        return noClasses().that().resideInAPackage("..redes..")
                .and(DescribedPredicate.describe("no son " + String.join(", ", permitidas),
                        clase -> !Set.of(permitidas).contains(clase.getName())))
                .should().accessTargetWhere(DescribedPredicate.describe("un cliente HTTP",
                        acceso -> esClienteHttp(acceso.getTargetOwner().getName())))
                .because("solo ClienteTiktok habla con TikTok (research R1, FR-017)");
    }

    private static final DescribedPredicate<JavaMethodCall> PUT_PATCH_DELETE = DescribedPredicate.describe(
            "un PUT, PATCH, DELETE o un método a elegir", llamada -> esClienteHttp(llamada.getTargetOwner().getName())
                    && PROHIBIDAS.contains(llamada.getName()));

    /** {@code clase} solo pide con GET y POST. */
    static ArchRule soloGetYPost(String clase) {
        return noClasses().that().haveFullyQualifiedName(clase).should().callMethodWhere(PUT_PATCH_DELETE)
                .because("el CRM solo lee de TikTok y toca su propio permiso (FR-017)");
    }

    private static final JavaClasses REDES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.renaser.crm.renaser_crm.redes");

    /** ClienteGraphMeta es el de Meta (specs/008) y lo vigila su propia regla, SoloLecturaMetaTest (T055). */
    private static final String[] PERMITIDAS = {ClienteTiktok.class.getName(), ClienteGraphMeta.class.getName(),
            // specs/014: la conexión de cuentas de Meta y el portero propio; los vigila SoloLecturaMetaTest.
            "com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ClienteConexionMeta",
            "com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.ClientePortero",
            // spec 050: el descargador de imágenes de los CDN de Meta; SoloLecturaMetaTest vigila que solo haga GET.
            "com.renaser.crm.renaser_crm.redes.analisis.infraestructura.DescargadorHttps"};

    @Test
    @DisplayName("en redes, solo ClienteTiktok (y ClienteGraphMeta, el de Meta) toca un cliente HTTP")
    void unSoloCliente() {
        soloEstosClientesHttp(PERMITIDAS).check(REDES);
    }

    @Test
    @DisplayName("ClienteTiktok solo pide con GET y POST")
    void soloGetYPostEnElCliente() {
        soloGetYPost(ClienteTiktok.class.getName()).check(REDES);
    }

    @Test
    @DisplayName("la regla de verdad muerde: otra clase de redes con RestClient o con java.net.http no pasa")
    void laReglaFalla() {
        JavaClasses saltan = new ClassFileImporter().importClasses(LectorQueSeSaltaElCliente.class,
                LectorQueUsaHttpClient.class);

        assertThatThrownBy(() -> soloEstosClientesHttp(PERMITIDAS).check(saltan))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(LectorQueSeSaltaElCliente.class.getSimpleName())
                .hasMessageContaining(LectorQueUsaHttpClient.class.getSimpleName());
        assertThatThrownBy(() -> soloGetYPost(LectorQueSeSaltaElCliente.class.getName()).check(saltan))
                .isInstanceOf(AssertionError.class).hasMessageContaining("delete");
    }

    @Test
    @DisplayName("y deja pasar a quien no habla con nadie, y a un permitido que solo hace GET y POST")
    void laReglaDejaPasar() {
        JavaClasses buenas = new ClassFileImporter().importClasses(TraductorSinHttp.class, ClienteQueLeeYCanjea.class);

        assertThatCode(() -> soloEstosClientesHttp(ClienteQueLeeYCanjea.class.getName()).check(buenas))
                .doesNotThrowAnyException();
        assertThatCode(() -> soloGetYPost(ClienteQueLeeYCanjea.class.getName()).check(buenas))
                .doesNotThrowAnyException();
    }

    // ------------------------------------------------------------------ clases de prueba (nunca se usan)

    /** Lo que la regla tiene que parar: un DELETE a TikTok desde redes, saltándose ClienteTiktok. */
    static class LectorQueSeSaltaElCliente {
        void borrar(RestClient tiktok) {
            tiktok.delete().uri("https://tiktok.prueba/v2/video/").retrieve();
        }
    }

    /** Otro cliente HTTP, saltándose ClienteTiktok. */
    static class LectorQueUsaHttpClient {
        Object leer(HttpClient cliente) throws Exception {
            return cliente.send(HttpRequest.newBuilder(URI.create("https://tiktok.prueba")).build(),
                    HttpResponse.BodyHandlers.discarding());
        }
    }

    /** Una clase de redes que no habla con nadie. */
    static class TraductorSinHttp {
        String titulo(String title, String descripcion) {
            return title != null ? title : descripcion;
        }
    }

    /** Lo que sí vale, para el permitido: un GET y un POST. */
    static class ClienteQueLeeYCanjea {
        void leerYCanjear(RestClient tiktok) {
            tiktok.get().uri("https://tiktok.prueba/v2/user/info/").retrieve();
            tiktok.post().uri("https://tiktok.prueba/v2/oauth/token/").retrieve();
        }
    }
}
