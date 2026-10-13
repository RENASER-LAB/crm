package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.aplicacion.AutorizacionTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;

/**
 * TikTok de {@code dev} y de las pruebas (specs/007, T018, research R5; constitución VI): una cuenta
 * FICTICIA, {@code @renaser_demo}, sin llamar a TikTok. Nada de esto describe una cuenta ni una persona
 * real.
 *
 * <ul>
 *   <li>«Conectar» vuelve en el acto: {@link #urlAutorizacion} es la propia ruta de vuelta del CRM (sin
 *       dominio, así sirve igual detrás de {@code ng serve}) con {@link #CODIGO} y los cuatro permisos;</li>
 *   <li>canjear, renovar y retirar viven en memoria: solo valen los permisos que este falso dio, y un
 *       reinicio los olvida (como la clave de cifrado temporal de {@code dev}: la conexión pide
 *       reconectar);</li>
 *   <li>la cuenta publica un vídeo cada dos días: los {@value #VIDEOS} últimos salen en la lectura, con ids
 *       y títulos fijos por fecha y vistas que crecen con los días, así la foto diaria tiene evolución.
 *       Uno lleva el título {@code <b>&</b>} (FR-011) y otro, ni título ni compartidos (un dato que falta
 *       queda nulo, nunca 0);</li>
 *   <li>los seguidores crecen 7 al día, para que la gráfica de {@code dev} no sea plana.</li>
 * </ul>
 *
 * <p>Las imágenes son SVG en una URL {@code data:} y los enlaces van a {@code tiktok.example}, un dominio
 * reservado que no existe: {@code dev} no llama a ningún sitio de fuera ni enlaza a una cuenta de verdad.
 * {@link #simular(Fallo)} reproduce los fallos de TikTok en las pruebas.
 */
public class TiktokFalso implements ImplementacionTiktok {

    /** El {@code open_id} de la cuenta ficticia. Inventado. */
    public static final String OPEN_ID = "open-id-ficticio-renaser-demo";
    /** El de otra cuenta ficticia, la de {@link Fallo#OTRA_CUENTA}. */
    public static final String OTRO_OPEN_ID = "open-id-ficticio-otra-cuenta";
    public static final String USUARIO = "renaser_demo";
    public static final String OTRO_USUARIO = "otra_cuenta_demo";
    /** El único código que este falso canjea. */
    public static final String CODIGO = "CODIGO-DE-PRUEBA";
    /** Los vídeos de la lectura: algo más que los 40 de {@code videos-maximos}, para que haya dos páginas. */
    public static final int VIDEOS = 45;
    public static final String TITULO_CON_HTML = "<b>&</b>";

    static final ZoneId LIMA = ZoneId.of("America/Lima");
    static final int VIDEOS_POR_PAGINA = 20;
    static final Duration DURA_ACCESO = Duration.ofHours(24);
    static final Duration DURA_RENOVACION = Duration.ofDays(365);

    /** Títulos ficticios, sin nombres de nadie: el de cada vídeo sale de su fecha. */
    private static final List<String> TITULOS = List.of(
            "Respira 4-7-8 antes de dormir",
            "Tres hábitos para una mañana tranquila",
            "Pausa activa de 60 segundos en la oficina",
            "Lo que nadie te cuenta del estrés",
            "Un minuto de gratitud",
            "Cómo sentarte frente a la pantalla",
            "Organiza tu semana sin agobio",
            "Meditación corta para empezar el día",
            "Señales de que necesitas un descanso",
            "Estiramientos para la espalda",
            "Cómo decir que no sin culpa",
            "Rutina de noche en cinco pasos");

    /**
     * Lo que se puede simular de TikTok. {@code ACCESO_INVALIDO} es de una sola vez: olvida los permisos
     * de acceso dados, como si hubieran caducado, y una renovación da otros que sí valen.
     */
    public enum Fallo { NINGUNO, CAIDO, LIMITE, ACCESO_INVALIDO, RENOVACION_RECHAZADA, FALTAN_PERMISOS, OTRA_CUENTA }

    private final Clock reloj;
    private final String rutaDeVuelta;
    private volatile Fallo fallo = Fallo.NINGUNO;

    /** Permiso dado → cuenta. Solo en memoria. */
    private final Map<String, String> accesos = new ConcurrentHashMap<>();
    private final Map<String, String> renovaciones = new ConcurrentHashMap<>();
    private final AtomicLong emitidos = new AtomicLong();

    /** @param rutaDeVuelta la de {@code renaser.redes.tiktok.redirect-uri}, sin dominio */
    public TiktokFalso(Clock reloj, String rutaDeVuelta) {
        this.reloj = reloj;
        this.rutaDeVuelta = rutaDeVuelta;
    }

    /** Para las pruebas y para ver los avisos en {@code dev}. {@code NINGUNO} lo deja como estaba. */
    public void simular(Fallo fallo) {
        Fallo elegido = fallo == null ? Fallo.NINGUNO : fallo;
        if (elegido == Fallo.ACCESO_INVALIDO) {
            accesos.clear();
            this.fallo = Fallo.NINGUNO;
            return;
        }
        this.fallo = elegido;
    }

    // ------------------------------------------------------------------ la autorización

    @Override
    public String urlAutorizacion(String state) {
        caido();
        return UriComponentsBuilder.fromPath(rutaDeVuelta)
                .queryParam("code", CODIGO)
                .queryParam("scopes", String.join(",", permisosConcedidos()))
                .queryParam("state", state)
                .encode().build().toUriString();
    }

    @Override
    public TokensTiktok canjear(String codigo) {
        caido();
        if (!CODIGO.equals(codigo)) {
            throw new FalloTiktok.Reconectar("El código de TikTok no vale o caducó.", "invalid_grant", null);
        }
        return emitir(fallo == Fallo.OTRA_CUENTA ? OTRO_OPEN_ID : OPEN_ID, permisosConcedidos());
    }

    @Override
    public TokensTiktok renovar(String renovacion) {
        caido();
        String openId = renovacion == null ? null : renovaciones.get(renovacion);
        if (fallo == Fallo.RENOVACION_RECHAZADA || openId == null) {
            throw new FalloTiktok.Reconectar("TikTok rechazó la renovación del permiso.", "invalid_grant", null);
        }
        // TikTok puede rotar el de renovación: el falso lo rota siempre, para que se note si no se guarda.
        renovaciones.remove(renovacion);
        return emitir(openId, AutorizacionTiktok.PERMISOS);
    }

    /** Retira todos los permisos de esa cuenta. Idempotente: uno desconocido no falla. */
    @Override
    public void retirar(String acceso) {
        caido();
        String openId = acceso == null ? null : accesos.get(acceso);
        if (openId == null) return;
        accesos.values().removeIf(openId::equals);
        renovaciones.values().removeIf(openId::equals);
    }

    // ------------------------------------------------------------------ las lecturas

    @Override
    public PerfilTiktok perfil(String acceso) {
        String openId = lectura(acceso);
        if (OTRO_OPEN_ID.equals(openId)) {
            return new PerfilTiktok(OTRO_OPEN_ID, OTRO_USUARIO, "Otra cuenta de prueba", imagenDePrueba("OC", 200, 200),
                    310L, 12L, 1_900L, 0L);
        }
        long n = hoy().toEpochDay() % 1000;
        return new PerfilTiktok(OPEN_ID, USUARIO, "Renaser Demo", imagenDePrueba("RD", 200, 200),
                12_000L + 7 * n, 180L + n / 50, 250_000L + 40 * n, (long) VIDEOS);
    }

    @Override
    public PaginaVideos videos(String acceso, Long cursor, int maximo) {
        String openId = lectura(acceso);
        if (OTRO_OPEN_ID.equals(openId)) return new PaginaVideos(List.of(), null, false);

        // Como TikTok [F4]: el cursor es un instante en milisegundos y la página trae los anteriores a él.
        List<VideoTiktok> anteriores = todos().stream()
                .filter(v -> cursor == null || v.publicadoEn().toEpochMilli() < cursor)
                .toList();
        List<VideoTiktok> pagina = anteriores.subList(0, Math.min(Math.clamp(maximo, 1, VIDEOS_POR_PAGINA),
                anteriores.size()));
        boolean hayMas = anteriores.size() > pagina.size();
        Long siguiente = hayMas ? pagina.getLast().publicadoEn().toEpochMilli() : null;
        return new PaginaVideos(pagina, siguiente, hayMas);
    }

    /**
     * Los {@value #VIDEOS} vídeos de la lectura, del más nuevo al más viejo: uno cada dos días (los días
     * pares), a las 09:00 de Lima, hasta ahora (ninguno en el futuro). El id, el título y la duración salen
     * de la fecha, así que el mismo vídeo es el mismo de un día para otro; sus contadores crecen con su edad.
     */
    private List<VideoTiktok> todos() {
        LocalDate hoy = hoy();
        LocalDate ultimo = hoy.toEpochDay() % 2 == 0 ? hoy : hoy.minusDays(1);
        if (publicado(ultimo).isAfter(reloj.instant())) ultimo = ultimo.minusDays(2);
        List<VideoTiktok> videos = new ArrayList<>(VIDEOS);
        for (int k = 0; k < VIDEOS; k++) {
            LocalDate dia = ultimo.minusDays(2L * k);
            long n = dia.toEpochDay() / 2;
            long edad = hoy.toEpochDay() - dia.toEpochDay();
            String id = "7" + String.format("%018d", dia.toEpochDay());
            int caso = (int) (n % VIDEOS);
            String titulo = caso == 0 ? TITULO_CON_HTML : caso == 20 ? null : TITULOS.get((int) (n % TITULOS.size()));
            long vistas = 300 + 180 * edad + (n % 7) * 25;
            videos.add(new VideoTiktok(id, publicado(dia), titulo,
                    15 + (int) (n % 6) * 9, "https://tiktok.example/@" + USUARIO + "/video/" + id,
                    imagenDePrueba("Video " + (k + 1), 1080, 1920), vistas, vistas / 12, vistas / 90,
                    caso == 20 ? null : vistas / 150));
        }
        return videos;
    }

    // ------------------------------------------------------------------ ayudas

    private static Instant publicado(LocalDate dia) {
        return dia.atTime(LocalTime.of(9, 0)).atZone(LIMA).toInstant();
    }

    private TokensTiktok emitir(String openId, List<String> permisos) {
        long n = emitidos.incrementAndGet();
        String acceso = "ACCESO-FALSO-" + n;
        String renovacion = "RENOVACION-FALSA-" + n;
        accesos.put(acceso, openId);
        renovaciones.put(renovacion, openId);
        Instant ahora = reloj.instant();
        return new TokensTiktok(openId, permisos, acceso, ahora.plus(DURA_ACCESO), renovacion,
                ahora.plus(DURA_RENOVACION));
    }

    private List<String> permisosConcedidos() {
        return fallo == Fallo.FALTAN_PERMISOS ? List.of("user.info.basic", "user.info.profile") : AutorizacionTiktok.PERMISOS;
    }

    /** La cuenta del permiso, o el fallo que toque. */
    private String lectura(String acceso) {
        caido();
        if (fallo == Fallo.LIMITE) throw new FalloTiktok.LimiteDeLlamadas(null);
        String openId = acceso == null ? null : accesos.get(acceso);
        if (openId == null) {
            throw new FalloTiktok.Reconectar("TikTok ya no acepta el permiso de la cuenta: hay que reconectar TikTok.",
                    "access_token_invalid", null);
        }
        return openId;
    }

    private void caido() {
        if (fallo == Fallo.CAIDO) throw new FalloTiktok.NoDisponible("TikTok no respondió bien. Prueba más tarde.");
    }

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(LIMA));
    }

    /** Un rectángulo gris con un rótulo, como SVG en una URL {@code data:}: no sale a ningún sitio. */
    static String imagenDePrueba(String rotulo, int ancho, int alto) {
        String svg = "<svg xmlns='http://www.w3.org/2000/svg' width='" + ancho + "' height='" + alto + "'>"
                + "<rect width='" + ancho + "' height='" + alto + "' fill='#c9d3dc'/>"
                + "<text x='" + ancho / 2 + "' y='" + alto / 2 + "' font-family='sans-serif' font-size='" + ancho / 12
                + "' text-anchor='middle' fill='#1f2933'>" + rotulo + "</text></svg>";
        return "data:image/svg+xml," + svg.replace("%", "%25").replace("#", "%23").replace("<", "%3C")
                .replace(">", "%3E").replace(" ", "%20");
    }
}
