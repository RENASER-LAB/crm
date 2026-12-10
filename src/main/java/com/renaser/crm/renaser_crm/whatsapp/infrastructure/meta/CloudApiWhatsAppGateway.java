package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;

/**
 * Implementación real de {@link WhatsAppGateway} sobre WhatsApp Cloud API (Graph).
 *
 * <p>Esta clase es la <b>única</b> que conoce la forma de los mensajes de Meta. El scheduler
 * no sabe qué es un {@code component} ni un {@code wamid}: sólo llama al puerto.
 *
 * <p>Se activa por configuración ({@code renaser.canal.proveedor=meta}). Pasar de fake a real
 * no toca una línea de Java.
 */
public class CloudApiWhatsAppGateway implements WhatsAppGateway {

    private static final Logger log = LoggerFactory.getLogger(CloudApiWhatsAppGateway.class);

    // Límites de Meta para mensajes interactivos, en caracteres.
    static final int MAX_BOTONES = 3;
    static final int MAX_FILAS = 10;
    static final int MAX_CUERPO = 1024;
    static final int MAX_TITULO_BOTON = 20;
    static final int MAX_TEXTO_LISTA = 20;
    static final int MAX_TITULO_FILA = 24;
    static final int MAX_DESCRIPCION_FILA = 72;
    static final int MAX_ID = 256;

    private final RestClient restClient;
    private final MetaProperties propiedades;

    public CloudApiWhatsAppGateway(RestClient restClient, MetaProperties propiedades) {
        this.restClient = restClient;
        this.propiedades = propiedades;
    }

    @Override
    public String sendTemplate(String to, String plantilla, List<String> params) {
        return enviar(to, cuerpoPlantilla(to, plantilla, params, null));
    }

    @Override
    public String sendTemplateConImagen(String to, String plantilla, List<String> params, MediaAdjunto imagen) {
        String mediaId = subirMedia(imagen);
        return enviar(to, cuerpoPlantilla(to, plantilla, params, Map.of("type", "image", "image", Map.of("id", mediaId))));
    }

    /** Meta descarga el archivo del enlace firmado; aquí no se sube nada (specs/019). */
    @Override
    public String sendTemplateConMedio(String to, String plantilla, List<String> params, MedioPorEnlace medio) {
        return enviar(to, cuerpoPlantilla(to, plantilla, params, Map.of("type", medio.tipo().deWhatsApp(),
                medio.tipo().deWhatsApp(), objetoMedio(medio, null))));
    }

    @Override
    public String sendMedio(String to, MedioPorEnlace medio, String pie) {
        Map<String, Object> cuerpo = base(to, medio.tipo().deWhatsApp());
        cuerpo.put(medio.tipo().deWhatsApp(), objetoMedio(medio, pie));
        return enviar(to, cuerpo);
    }

    private static Map<String, Object> objetoMedio(MedioPorEnlace medio, String pie) {
        Map<String, Object> objeto = new LinkedHashMap<>();
        objeto.put("link", medio.enlace());
        if (pie != null && !pie.isBlank() && medio.tipo() != MedioPorEnlace.Tipo.AUDIO) {
            objeto.put("caption", pie);
        }
        if (medio.tipo() == MedioPorEnlace.Tipo.DOCUMENTO && medio.nombreArchivo() != null) {
            objeto.put("filename", medio.nombreArchivo());
        }
        return objeto;
    }

    @Override
    public String sendText(String to, String texto) {
        Map<String, Object> cuerpo = base(to, "text");
        // Con un enlace, WhatsApp muestra su tarjeta (la de Google Maps trae la miniatura del mapa);
        // sin él, la persona ve una URL suelta.
        cuerpo.put("text", Map.of("preview_url", texto != null && texto.contains("https://"), "body", texto));
        return enviar(to, cuerpo);
    }

    @Override
    public String sendImage(String to, byte[] png, String caption) {
        String mediaId = subirMedia(MediaAdjunto.png(png, "imagen.png"));
        Map<String, Object> imagen = new LinkedHashMap<>();
        imagen.put("id", mediaId);
        if (caption != null && !caption.isBlank()) {
            imagen.put("caption", caption);
        }
        Map<String, Object> cuerpo = base(to, "image");
        cuerpo.put("image", imagen);
        return enviar(to, cuerpo);
    }

    @Override
    public String sendLocation(String to, double lat, double lng, String nombre) {
        Map<String, Object> ubicacion = new LinkedHashMap<>();
        ubicacion.put("latitude", lat);
        ubicacion.put("longitude", lng);
        if (nombre != null && !nombre.isBlank()) {
            ubicacion.put("name", nombre);
        }
        Map<String, Object> cuerpo = base(to, "location");
        cuerpo.put("location", ubicacion);
        return enviar(to, cuerpo);
    }

    @Override
    public String sendInteractive(String to, MensajeInteractivo mensaje) {
        return enviar(to, cuerpoInteractivo(to, mensaje));
    }

    // ------------------------------------------------------------------ cuerpo

    private Map<String, Object> base(String to, String tipo) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("messaging_product", "whatsapp");
        cuerpo.put("recipient_type", "individual");
        cuerpo.put("to", Telefono.paraProveedor(to));
        cuerpo.put("type", tipo);
        return cuerpo;
    }

    /**
     * El orden de {@code params} es el orden de {@code {{1}}…{{n}}} de
     * {@code contracts/templates.md}. Por eso el puerto recibe una lista: con un mapa, el
     * orden sería un accidente.
     */
    private Map<String, Object> cuerpoPlantilla(String to, String plantilla, List<String> params,
                                                Map<String, Object> cabecera) {
        List<Map<String, Object>> componentes = new ArrayList<>();
        if (cabecera != null) {
            componentes.add(Map.of("type", "header", "parameters", List.of(cabecera)));
        }
        if (params != null && !params.isEmpty()) {
            List<Map<String, Object>> parametros = params.stream()
                    .map(v -> Map.<String, Object>of("type", "text", "text", v == null ? "" : v))
                    .toList();
            componentes.add(Map.of("type", "body", "parameters", parametros));
        }

        Map<String, Object> template = new LinkedHashMap<>();
        template.put("name", plantilla);
        template.put("language", Map.of("code", propiedades.idiomaPlantillas()));
        if (!componentes.isEmpty()) {
            template.put("components", componentes);
        }

        Map<String, Object> cuerpo = base(to, "template");
        cuerpo.put("template", template);
        return cuerpo;
    }

    /**
     * {@code type: interactive}, con {@code button} o {@code list} según lo que traiga el mensaje.
     *
     * <p>Los textos que se pasan del límite <b>se recortan, no se rechazan</b>: Meta devuelve un 400
     * por un título de 21 caracteres, y perder el menú entero porque alguien escribió
     * «Próximos eventos del mes» en la configuración es peor que verlo acabado en «…». Lo que no
     * se recorta es el {@code id}: vuelve tal cual en el webhook y es lo que dice qué se tocó; uno
     * recortado volvería distinto y no casaría con nada, así que ahí sí se falla.
     */
    Map<String, Object> cuerpoInteractivo(String to, MensajeInteractivo mensaje) {
        if (mensaje == null || mensaje.botones().isEmpty() == mensaje.filas().isEmpty()) {
            throw new IllegalArgumentException("un mensaje interactivo lleva botones o filas, exactamente uno de los dos");
        }
        if (mensaje.texto() == null || mensaje.texto().isBlank()) {
            throw new IllegalArgumentException("un mensaje interactivo necesita cuerpo");
        }

        Map<String, Object> interactivo = new LinkedHashMap<>();
        interactivo.put("type", mensaje.esLista() ? "list" : "button");
        interactivo.put("body", Map.of("text", recortar(mensaje.texto(), MAX_CUERPO)));
        interactivo.put("action", mensaje.esLista() ? accionLista(mensaje) : accionBotones(mensaje));

        Map<String, Object> cuerpo = base(to, "interactive");
        cuerpo.put("interactive", interactivo);
        return cuerpo;
    }

    private static Map<String, Object> accionBotones(MensajeInteractivo mensaje) {
        List<Map<String, Object>> botones = primeras(mensaje.botones(), MAX_BOTONES, "botones").stream()
                .map(b -> Map.<String, Object>of(
                        "type", "reply",
                        "reply", Map.of("id", idValido(b), "title", titulo(b, MAX_TITULO_BOTON))))
                .toList();
        return Map.of("buttons", botones);
    }

    /**
     * Una sola sección y sin título: Meta sólo exige {@code title} cuando hay varias, y un menú de
     * hasta diez opciones no necesita agruparse.
     */
    private static Map<String, Object> accionLista(MensajeInteractivo mensaje) {
        List<Map<String, Object>> filas = primeras(mensaje.filas(), MAX_FILAS, "filas").stream()
                .map(f -> {
                    Map<String, Object> fila = new LinkedHashMap<>();
                    fila.put("id", idValido(f));
                    fila.put("title", titulo(f, MAX_TITULO_FILA));
                    if (f.descripcion() != null && !f.descripcion().isBlank()) {
                        fila.put("description", recortar(f.descripcion(), MAX_DESCRIPCION_FILA));
                    }
                    return fila;
                })
                .toList();
        String boton = mensaje.textoLista() == null || mensaje.textoLista().isBlank()
                ? "Ver opciones"
                : mensaje.textoLista();
        Map<String, Object> accion = new LinkedHashMap<>();
        accion.put("button", recortar(boton, MAX_TEXTO_LISTA));
        accion.put("sections", List.of(Map.of("rows", filas)));
        return accion;
    }

    /** Las que sobran se quedan fuera con aviso: mejor un menú corto que ninguno. */
    private static List<MensajeInteractivo.Opcion> primeras(List<MensajeInteractivo.Opcion> opciones, int maximo,
                                                             String que) {
        if (opciones.size() <= maximo) {
            return opciones;
        }
        log.warn("whatsapp.outbound.interactivo_recortado {}={} maximo={}", que, opciones.size(), maximo);
        return opciones.subList(0, maximo);
    }

    private static String idValido(MensajeInteractivo.Opcion opcion) {
        if (opcion == null || opcion.id() == null || opcion.id().isBlank()) {
            throw new IllegalArgumentException("opción de mensaje interactivo sin id");
        }
        if (opcion.id().length() > MAX_ID) {
            throw new IllegalArgumentException("id de opción de más de " + MAX_ID + " caracteres");
        }
        return opcion.id();
    }

    /** Meta rechaza un título vacío; a falta de uno, el id es mejor que un botón en blanco. */
    private static String titulo(MensajeInteractivo.Opcion opcion, int maximo) {
        String titulo = opcion.titulo() == null || opcion.titulo().isBlank() ? opcion.id() : opcion.titulo();
        return recortar(titulo, maximo);
    }

    /**
     * Recorta a {@code maximo} caracteres terminando en «…». Cuenta por code points y no por
     * {@code char}: un emoji son dos {@code char}, y partirlo por la mitad deja un carácter roto
     * que Meta rechaza.
     */
    static String recortar(String texto, int maximo) {
        String limpio = texto.strip();
        if (limpio.codePointCount(0, limpio.length()) <= maximo) {
            return limpio;
        }
        int corte = limpio.offsetByCodePoints(0, maximo - 1);
        return limpio.substring(0, corte).stripTrailing() + "…";
    }

    // ------------------------------------------------------------------ transporte

    private String enviar(String to, Map<String, Object> cuerpo) {
        MetaRespuestaEnvio respuesta = conReintentos(
                () -> restClient.post()
                        .uri(propiedades.urlMensajes())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(cuerpo)
                        .retrieve()
                        .body(MetaRespuestaEnvio.class),
                "messages");

        String id = respuesta == null ? null : respuesta.primerMessageId();
        if (id == null) {
            throw new MetaApiException("Graph API respondio sin messages[].id", 200, false);
        }
        log.info("whatsapp.outbound.proveedor_acepto to={} tipo={}",
                Telefono.enmascarar(to), cuerpo.get("type"));
        return id;
    }

    /**
     * Sube la media y devuelve su id. Meta exige el id en la cabecera de la plantilla; la
     * imagen no viaja en el mismo mensaje.
     */
    private String subirMedia(MediaAdjunto adjunto) {
        ByteArrayResource archivo = new ByteArrayResource(adjunto.contenido()) {
            @Override
            public String getFilename() {
                return adjunto.nombreArchivo();
            }
        };
        MultiValueMap<String, Object> partes = new LinkedMultiValueMap<>();
        partes.add("messaging_product", "whatsapp");
        partes.add("type", adjunto.mimeType());
        partes.add("file", archivo);

        MetaRespuestaMedia respuesta = conReintentos(
                () -> restClient.post()
                        .uri(propiedades.urlMedia())
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(partes)
                        .retrieve()
                        .body(MetaRespuestaMedia.class),
                "media");

        if (respuesta == null || respuesta.id() == null) {
            throw new MetaApiException("Graph API respondio sin id de media", 200, false);
        }
        return respuesta.id();
    }

    /**
     * Reintento acotado y sólo para errores transitorios. Nunca infinito, nunca sobre 4xx
     * permanentes: reintentar un rechazo del proveedor sólo acelera la quema del número.
     */
    private <T> T conReintentos(java.util.function.Supplier<T> llamada, String operacion) {
        int maximo = Math.max(1, propiedades.maxIntentosProveedor());
        MetaApiException ultimo = null;
        for (int intento = 1; intento <= maximo; intento++) {
            try {
                return llamada.get();
            } catch (org.springframework.web.client.RestClientResponseException e) {
                ultimo = clasificar(e);
            } catch (org.springframework.web.client.ResourceAccessException e) {
                ultimo = new MetaApiException("red/timeout hacia Graph API", e, true);
            }
            if (!ultimo.esTransitorio() || intento == maximo) {
                log.warn("whatsapp.outbound.proveedor_error op={} intento={}/{} transitorio={} detalle={}",
                        operacion, intento, maximo, ultimo.esTransitorio(), ultimo.getMessage());
                throw ultimo;
            }
            esperar(200L * intento);
        }
        throw ultimo;
    }

    /** 429 y 5xx son transitorios. El resto, no. Nunca se vuelca el cuerpo completo al log. */
    private static MetaApiException clasificar(org.springframework.web.client.RestClientResponseException e) {
        int status = e.getStatusCode().value();
        boolean transitorio = status == 429 || status >= 500;
        return new MetaApiException("Graph API HTTP " + status + " " + resumen(e), status, transitorio);
    }

    private static String resumen(org.springframework.web.client.RestClientResponseException e) {
        String cuerpo = e.getResponseBodyAsString();
        if (cuerpo == null || cuerpo.isBlank()) {
            return "";
        }
        return cuerpo.substring(0, Math.min(cuerpo.length(), 300));
    }

    private static void esperar(long milisegundos) {
        try {
            Thread.sleep(milisegundos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MetaApiException("reintento interrumpido", e, false);
        }
    }
}
