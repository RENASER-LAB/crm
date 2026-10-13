package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexion;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideoRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideoRepository;

/**
 * Lo leído de TikTok, 10 minutos en memoria, y la copia desde la última foto si TikTok falla (specs/007, T037,
 * research R7; FR-010). El mismo mecanismo que {@link CacheRedes}:
 * <ul>
 *   <li>un solo cálculo por clave: dos peticiones a la vez preguntan a TikTok una vez;</li>
 *   <li>{@code actualizar} olvida lo guardado y pregunta de nuevo;</li>
 *   <li>un fallo no se guarda: la siguiente petición vuelve a intentarlo.</li>
 * </ul>
 *
 * <p>Las claves llevan el id de la conexión ({@code tiktok:perfil:<id>} y {@code tiktok:videos:<id>}): al
 * conectar otra cuenta, lo de la anterior no se sirve; y antes de mirar la memoria se comprueba que la conexión
 * sigue {@code ACTIVA}, así que tras desconectar o pasar a «Reconectar» no se sirve nada en vivo.
 *
 * <p><b>La copia es la última foto guardada</b>, no una tabla de JSON aparte: si hay un {@link FalloTiktok}
 * (salvo sin la app), se devuelve la última foto de la cuenta (la vigente o, sin ninguna, la última que se
 * conectó), marcada {@code copia}, con la hora de la foto y el motivo. Sin foto, el fallo sigue. La copia no
 * tiene foto de perfil ni portadas: sus URL caducan y no se guardan.
 */
@Service
public class CacheTiktok {

    /** FR-010, como Instagram. */
    public static final Duration VIDA = Duration.ofMinutes(10);
    static final ZoneId LIMA = ZoneId.of("America/Lima");

    /**
     * El perfil leído.
     *
     * @param openId     la cuenta; no sale a ninguna respuesta
     * @param dia        el día (de Lima) de las cifras: hoy en vivo; el de la foto en la copia
     * @param generadoEn cuándo se leyó de TikTok o, en la copia, cuándo se tomó la foto
     */
    public record PerfilLeido(String openId, PerfilTiktok perfil, LocalDate dia, Instant generadoEn, boolean copia,
                              String copiaMotivo) {
    }

    /** Los vídeos leídos, de más nuevo a más viejo; los mismos campos que {@link PerfilLeido}. */
    public record VideosLeidos(String openId, List<VideoTiktok> videos, LocalDate dia, Instant generadoEn,
                               boolean copia, String copiaMotivo) {

        public VideosLeidos {
            videos = videos == null ? List.of() : List.copyOf(videos);
        }
    }

    private record Entrada(Instant creada, CompletableFuture<Object> valor) {
    }

    private final ConexionesTiktok conexiones;
    private final TiktokConexionRepository repositorioConexiones;
    private final TiktokFotoCuentaRepository fotosCuenta;
    private final TiktokFotoVideoRepository fotosVideo;
    private final TiktokVideoRepository videos;
    private final Clock reloj;
    private final Map<String, Entrada> memoria = new ConcurrentHashMap<>();

    public CacheTiktok(ConexionesTiktok conexiones, TiktokConexionRepository repositorioConexiones,
                       TiktokFotoCuentaRepository fotosCuenta, TiktokFotoVideoRepository fotosVideo,
                       TiktokVideoRepository videos, Clock reloj) {
        this.conexiones = conexiones;
        this.repositorioConexiones = repositorioConexiones;
        this.fotosCuenta = fotosCuenta;
        this.fotosVideo = fotosVideo;
        this.videos = videos;
        this.reloj = reloj;
    }

    /**
     * El perfil con sus cifras de ahora, o la copia desde la última foto.
     *
     * @throws FalloTiktok sin la app, o si TikTok falla y no hay ninguna foto
     */
    public PerfilLeido perfil(boolean actualizar) {
        try {
            TiktokConexion conexion = conexiones.activa();
            String openId = conexion.getOpenId();
            return obtener("tiktok:perfil:" + conexion.getId(), actualizar, PerfilLeido.class,
                    () -> new PerfilLeido(openId, conexiones.leerPerfil(), hoy(), reloj.instant(), false, null));
        } catch (FalloTiktok e) {
            if (e instanceof FalloTiktok.SinApp) throw e;
            return copiaDePerfil(e.getMessage()).orElseThrow(() -> e);
        }
    }

    /**
     * Los vídeos recientes, o los de la última foto (sin portada).
     *
     * @throws FalloTiktok sin la app, o si TikTok falla y no hay ninguna foto
     */
    public VideosLeidos videos(boolean actualizar) {
        try {
            TiktokConexion conexion = conexiones.activa();
            String openId = conexion.getOpenId();
            return obtener("tiktok:videos:" + conexion.getId(), actualizar, VideosLeidos.class,
                    () -> new VideosLeidos(openId, conexiones.leerVideos(), hoy(), reloj.instant(), false, null));
        } catch (FalloTiktok e) {
            if (e instanceof FalloTiktok.SinApp) throw e;
            return copiaDeVideos(e.getMessage()).orElseThrow(() -> e);
        }
    }

    /** Olvida todo lo guardado en memoria (las fotos siguen). Para las pruebas de integración. */
    public void olvidar() {
        memoria.clear();
    }

    /** Cuántas entradas hay en memoria. Para las pruebas de la limpieza. */
    int enMemoria() {
        return memoria.size();
    }

    // ------------------------------------------------------------------ la copia

    /** La cuenta de la que sale la copia: la vigente o, sin ninguna, la última que se conectó. */
    private Optional<String> cuentaDeLaCopia() {
        return repositorioConexiones.findByVigenteTrue()
                .or(repositorioConexiones::findFirstByOrderByConectadaEnDesc)
                .map(TiktokConexion::getOpenId);
    }

    private Optional<PerfilLeido> copiaDePerfil(String motivo) {
        return cuentaDeLaCopia().flatMap(openId -> fotosCuenta.findFirstByOpenIdOrderByDiaDesc(openId)
                .map(f -> new PerfilLeido(openId, new PerfilTiktok(openId, f.getUsuario(), f.getNombre(), null,
                        f.getSeguidores(), f.getSeguidos(), f.getMeGusta(), f.getVideos()), f.getDia(), f.getTomadaEn(),
                        true, motivo)));
    }

    private Optional<VideosLeidos> copiaDeVideos(String motivo) {
        return cuentaDeLaCopia().flatMap(openId -> fotosCuenta.findFirstByOpenIdOrderByDiaDesc(openId).map(f -> {
            List<TiktokFotoVideo> deEseDia = fotosVideo.findByOpenIdAndDia(openId, f.getDia());
            Map<String, TiktokVideo> datos = videos.findByOpenIdAndVideoIdIn(openId,
                            deEseDia.stream().map(TiktokFotoVideo::getVideoId).toList()).stream()
                    .collect(Collectors.toMap(TiktokVideo::getVideoId, Function.identity()));
            List<VideoTiktok> lista = deEseDia.stream()
                    .map(fv -> {
                        TiktokVideo v = datos.get(fv.getVideoId());
                        return new VideoTiktok(fv.getVideoId(), v == null ? null : v.getPublicadoEn(),
                                v == null ? null : v.getTitulo(), v == null ? null : v.getDuracionS(),
                                v == null ? null : v.getEnlace(), null, fv.getVistas(), fv.getMeGusta(),
                                fv.getComentarios(), fv.getCompartidos());
                    })
                    // Como la lectura: de más nuevo a más viejo.
                    .sorted(Comparator.comparing(VideoTiktok::publicadoEn,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
            return new VideosLeidos(openId, lista, f.getDia(), f.getTomadaEn(), true, motivo);
        }));
    }

    // ------------------------------------------------------------------ el mecanismo

    private <T> T obtener(String clave, boolean actualizar, Class<T> tipo, Supplier<T> calcular) {
        if (actualizar) memoria.remove(clave);

        Instant ahora = reloj.instant();
        Entrada nueva = new Entrada(ahora, new CompletableFuture<>());
        Entrada entrada = memoria.compute(clave, (k, actual) -> vigente(actual, ahora) ? actual : nueva);

        if (entrada == nueva) {
            memoria.entrySet().removeIf(e -> e.getValue().valor().isDone() && !vigente(e.getValue(), ahora));
            try {
                nueva.valor().complete(calcular.get());
            } catch (RuntimeException e) {
                memoria.remove(clave, nueva);
                nueva.valor().completeExceptionally(e);
            }
        }

        try {
            return tipo.cast(entrada.valor().get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloTiktok.NoDisponible("Se interrumpió la lectura de TikTok.");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw new FalloTiktok.NoDisponible("No se pudo leer de TikTok.");
        }
    }

    /** Una entrada vale si aún se está calculando o si se terminó bien hace menos de 10 minutos. */
    private static boolean vigente(Entrada entrada, Instant ahora) {
        if (entrada == null) return false;
        if (!entrada.valor().isDone()) return true;
        return !entrada.valor().isCompletedExceptionally()
                && Duration.between(entrada.creada(), ahora).compareTo(VIDA) < 0;
    }

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(LIMA));
    }
}
