package com.renaser.crm.renaser_crm.campanas;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.campanas.*}. Fake ⇄ real del almacén por configuración, igual que
 * {@code renaser.agente.modo}: nunca por código.
 *
 * @param almacen           {@code disco} (dev, tests) o {@code s3}
 * @param s3Bucket          bucket de las landings (solo con {@code almacen=s3})
 * @param s3Region          región del bucket
 * @param discoDir          carpeta del almacén en disco
 * @param apiBase           origen del CRM que se escribe en el HTML final ({@code https://crm.renaser.pe});
 *                          el registro es {@code apiBase + /api/intake}. Absoluto: el HTML vivirá en otro dominio
 * @param maxBytes          tamaño máximo del HTML subido
 * @param revisionTimeoutMs presupuesto HTTP del revisor con IA (el agente corta a los 45 s)
 * @param revisionAsync     la revisión corre en otro hilo; {@code false} en tests para que sea determinista
 * @param bot               ruta del bot por campaña, enlace {@code (c:…)} y búsqueda de origen. Apagado por
 *                          defecto: el bot se comporta exactamente como antes de esta funcionalidad
 * @param consentimiento    texto y versión que acepta la persona en el HTML final
 * @param prefijoPais       prefijo para un teléfono escrito sin código de país
 * @param whatsapp          botón «Recibir mi entrada por WhatsApp» de la landing: número del bot y saludo.
 *                          Sin número, no hay botón
 * @param flyers            el flyer de cada campaña: el fondo con IA y lo que cobra cada modelo
 */
@ConfigurationProperties(prefix = "renaser.campanas")
public record CampanasProperties(
        String almacen,
        String s3Bucket,
        String s3Region,
        String discoDir,
        String apiBase,
        Integer maxBytes,
        Integer revisionTimeoutMs,
        Boolean revisionAsync,
        Boolean bot,
        Consentimiento consentimiento,
        String prefijoPais,
        Whatsapp whatsapp,
        Flyers flyers) {

    public record Consentimiento(String version, String texto) {
    }

    /** @param saludo lo que va antes de {@code (slug) (c:código)} en el mensaje al bot */
    public record Whatsapp(String numero, String saludo) {
    }

    /**
     * @param fondosIa fondo sintético con IA (historia 5). Apagado por defecto: la pantalla del flyer dice que no
     *                 está disponible y todo lo demás funciona igual
     * @param precios  la tarifa de cada modelo, con la clave tal como la informa el agente en {@code uso.modelo}
     *                 ({@code deepseek-flash}). Un modelo sin tarifa deja el costo en nulo, «desconocido», nunca en 0
     * @param marca    el bloque de marca del flyer (FR-029)
     * @param redaccionTimeoutMs cuánto espera el CRM al redactor: algo más que los 45 s del agente, para
     *                 recibir su «no disponible» con el motivo en vez de cortar antes. 50 000 por defecto
     * @param fondos   el servicio de imágenes del fondo, que solo se usa con {@code fondosIa}
     */
    public record Flyers(Boolean fondosIa, Map<String, Tarifa> precios, Marca marca, Long redaccionTimeoutMs,
                         Fondos fondos) {

        public Flyers {
            fondosIa = fondosIa != null && fondosIa;
            precios = precios == null ? Map.of() : Map.copyOf(precios);
            marca = marca == null ? new Marca(null, null) : marca;
            redaccionTimeoutMs = redaccionTimeoutMs == null || redaccionTimeoutMs <= 0 ? 50_000L : redaccionTimeoutMs;
            fondos = fondos == null ? new Fondos(null, null, null, null, null, null) : fondos;
        }

        public Optional<Tarifa> tarifa(String modelo) {
            return modelo == null ? Optional.empty() : Optional.ofNullable(precios.get(modelo));
        }
    }

    /**
     * El servicio de imágenes del fondo sintético (specs/003, R8, T042): la API de imágenes de OpenAI
     * por HTTP directo. Entrevista de T042: GPT Image 1 Mini, una sola imagen vertical para los tres
     * formatos y calidad media.
     *
     * @param url       la base de la API, {@code https://api.openai.com/v1} si no se configura otra
     * @param apiKey    solo por variable de entorno ({@code RENASER_FLYERS_FONDOS_API_KEY}); sin ella, el
     *                  fondo no está disponible. Nunca sale en {@link #toString()}
     * @param modelo    {@code gpt-image-1-mini}; es también la clave de su tarifa en {@code precios}
     * @param calidad   {@code medium}
     * @param tamano    {@code 1024x1536}: una sola imagen vertical que se recorta para cada formato
     * @param timeoutMs cuánto se espera a la imagen; 120 000 por defecto
     */
    public record Fondos(String url, String apiKey, String modelo, String calidad, String tamano, Long timeoutMs) {

        public Fondos {
            url = url == null || url.isBlank() ? "https://api.openai.com/v1" : url.strip();
            apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey.strip();
            modelo = modelo == null || modelo.isBlank() ? "gpt-image-1-mini" : modelo.strip();
            calidad = calidad == null || calidad.isBlank() ? "medium" : calidad.strip();
            tamano = tamano == null || tamano.isBlank() ? "1024x1536" : tamano.strip();
            timeoutMs = timeoutMs == null || timeoutMs <= 0 ? 120_000L : timeoutMs;
        }

        public boolean tieneClave() {
            return apiKey != null;
        }

        /** Sin la clave: un registro la imprimiría entera. */
        @Override
        public String toString() {
            return "Fondos[url=" + url + ", apiKey=" + (apiKey == null ? "no" : "***") + ", modelo=" + modelo
                    + ", calidad=" + calidad + ", tamano=" + tamano + ", timeoutMs=" + timeoutMs + "]";
        }
    }

    /**
     * El bloque de marca del flyer (entrevista de T014): RENASER, sin firma hasta que la haya. La
     * plantilla pone la firma si existe y, si no, el nombre.
     *
     * @param nombre {@code RENASER} si no se configura otro
     * @param firma  {@code null} si no hay; en blanco cuenta como que no hay
     */
    public record Marca(String nombre, String firma) {

        public Marca {
            nombre = nombre == null || nombre.isBlank() ? "RENASER" : nombre.strip();
            firma = firma == null || firma.isBlank() ? null : firma.strip();
        }
    }

    /**
     * Lo que cobra un modelo. Sin {@code valle} o sin {@code horasPico}, rige siempre {@code pico}.
     *
     * @param pico      precios en hora pico, o los únicos si el proveedor no distingue
     * @param valle     precios fuera de hora pico
     * @param horasPico franjas {@code HH:mm-HH:mm} en UTC, de lunes a viernes. DeepSeek exceptúa los feriados de
     *                  China, que aquí no se conocen: esos días el costo sale algo por encima, nunca por debajo
     */
    public record Tarifa(Precio pico, Precio valle, List<String> horasPico) {

        public Tarifa {
            if (pico == null) {
                throw new IllegalArgumentException("Una tarifa necesita al menos los precios de hora pico");
            }
            horasPico = horasPico == null ? List.of() : List.copyOf(horasPico);
            // Una franja mal escrita impide arrancar: mejor eso que un costo calculado mal en silencio.
            horasPico.forEach(Tarifa::franja);
        }

        /** El precio que rige en ese instante. */
        public Precio vigente(Instant cuando) {
            if (valle == null || horasPico.isEmpty()) {
                return pico;
            }
            OffsetDateTime utc = cuando.atOffset(ZoneOffset.UTC);
            if (utc.getDayOfWeek() == DayOfWeek.SATURDAY || utc.getDayOfWeek() == DayOfWeek.SUNDAY) {
                return valle;
            }
            LocalTime hora = utc.toLocalTime();
            boolean enPico = horasPico.stream()
                    .map(Tarifa::franja)
                    .anyMatch(franja -> !hora.isBefore(franja[0]) && hora.isBefore(franja[1]));
            return enPico ? pico : valle;
        }

        /** {@code "01:00-04:00"} → desde (incluida) y hasta (excluida). Una franja no cruza la medianoche. */
        private static LocalTime[] franja(String texto) {
            String[] partes = texto == null ? new String[0] : texto.strip().split("-");
            try {
                if (partes.length == 2) {
                    LocalTime desde = LocalTime.parse(partes[0].strip());
                    LocalTime hasta = LocalTime.parse(partes[1].strip());
                    if (desde.isBefore(hasta)) {
                        return new LocalTime[] {desde, hasta};
                    }
                }
            } catch (DateTimeParseException e) {
                // cae al error de abajo, que dice qué se esperaba
            }
            throw new IllegalArgumentException("Franja de hora pico inválida: «" + texto
                    + "». Se espera HH:mm-HH:mm en UTC, sin cruzar la medianoche");
        }
    }

    /**
     * USD por millón de tokens.
     *
     * @param entrada      entrada sin caché
     * @param entradaCache entrada que el proveedor sirvió de su caché. Nulo: toda la entrada se cobra como
     *                     {@code entrada}
     * @param salida       salida
     */
    public record Precio(BigDecimal entrada, BigDecimal entradaCache, BigDecimal salida) {

        public Precio {
            if (entrada == null || salida == null) {
                throw new IllegalArgumentException("Un precio necesita la entrada y la salida");
            }
            if (entrada.signum() < 0 || salida.signum() < 0 || (entradaCache != null && entradaCache.signum() < 0)) {
                throw new IllegalArgumentException("Un precio no puede ser negativo");
            }
        }
    }

    public CampanasProperties {
        almacen = almacen == null || almacen.isBlank() ? "disco" : almacen;
        discoDir = discoDir == null || discoDir.isBlank() ? "target/campanas" : discoDir;
        s3Region = s3Region == null || s3Region.isBlank() ? "us-east-1" : s3Region;
        apiBase = apiBase == null ? "" : apiBase.replaceAll("/+$", "");
        maxBytes = maxBytes == null ? 5 * 1024 * 1024 : maxBytes;
        revisionTimeoutMs = revisionTimeoutMs == null ? 50_000 : revisionTimeoutMs;
        revisionAsync = revisionAsync == null || revisionAsync;
        bot = bot != null && bot;
        prefijoPais = prefijoPais == null || prefijoPais.isBlank() ? "+51" : prefijoPais;
        String numero = whatsapp == null || whatsapp.numero() == null ? "" : whatsapp.numero().replaceAll("\\D", "");
        String saludo = whatsapp == null || whatsapp.saludo() == null || whatsapp.saludo().isBlank()
                ? "Hola, ya me registré, quiero mi entrada" : whatsapp.saludo().strip();
        whatsapp = new Whatsapp(numero, saludo);
        flyers = flyers == null ? new Flyers(null, null, null, null, null) : flyers;
        // El mismo texto que acepta quien se inscribe en la landing y el que el feed publica al bot
        // de conversación (intake.ConsentimientoWhatsApp).
        consentimiento = consentimiento == null
                ? new Consentimiento("2026-09-v1",
                        "Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y "
                                + "la información de esta sesión. Puedo pedir la baja en cualquier momento "
                                + "respondiendo BAJA.")
                : consentimiento;
    }

    public String endpointRegistro() {
        return apiBase + "/api/intake";
    }
}
