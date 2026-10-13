package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok.PerfilLeido;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok.VideosLeidos;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Cambio;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Cifras;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Cuenta;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Periodo;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.PuntoSerie;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Resumen;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Video;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok.Videos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.VideoTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideoRepository;

/**
 * Resumen y Contenido de TikTok (specs/007, T038 y T043, research R8 y R9): las cuentas que no se inventan.
 *
 * <ul>
 *   <li><b>El periodo</b> son los últimos 7, 14 o 30 días en días de Lima: de {@code hoy - dias} a hoy, así el
 *       cambio de «7 días» es el de hoy contra la foto de hace una semana.</li>
 *   <li><b>Las cifras de ahora</b> son las de la lectura en vivo, o las de la última foto si TikTok falló
 *       ({@code copia}).</li>
 *   <li><b>El cambio</b> es ahora menos la primera foto del periodo, con su fecha. Hace falta que esa foto sea
 *       de un día anterior al de «ahora»; si no, con menos de dos puntos, no viene y {@code datosDesde} dice
 *       desde cuándo hay fotos.</li>
 *   <li><b>La serie de seguidores</b> tiene solo los días con foto: un día sin foto es un hueco, nunca se
 *       rellena.</li>
 *   <li><b>Las vistas ganadas</b> de un vídeo son las de ahora menos las de su primera foto del periodo (de un
 *       día anterior); sin esa foto, no vienen.</li>
 *   <li><b>Un dato que falta queda nulo</b> y no viaja en el JSON: nunca 0 (FR-015). Alcance, tiempo de
 *       visionado, fuentes de tráfico y audiencia van siempre en {@code noDisponibles}.</li>
 * </ul>
 */
@Service
public class ResumenesTiktok {

    /** Los periodos de la pantalla, como en Instagram. */
    public static final Set<Integer> PERIODOS = Set.of(7, 14, 30);
    /** Lo que TikTok no da para una cuenta que no es de Empresa (FR-015). */
    public static final List<String> NO_DISPONIBLES = List.of("ALCANCE", "TIEMPO_DE_VISIONADO", "FUENTES_DE_TRAFICO",
            "AUDIENCIA");
    static final ZoneId LIMA = ZoneId.of("America/Lima");

    private final CacheTiktok cache;
    private final TiktokFotoCuentaRepository fotosCuenta;
    private final TiktokFotoVideoRepository fotosVideo;
    private final Clock reloj;

    public ResumenesTiktok(CacheTiktok cache, TiktokFotoCuentaRepository fotosCuenta,
                           TiktokFotoVideoRepository fotosVideo, Clock reloj) {
        this.cache = cache;
        this.fotosCuenta = fotosCuenta;
        this.fotosVideo = fotosVideo;
        this.reloj = reloj;
    }

    /**
     * El Resumen de la cuenta en un periodo (FR-008).
     *
     * @throws IllegalArgumentException si {@code dias} no es 7, 14 o 30 (400)
     * @throws FalloTiktok              sin la app (503), o sin conexión ni foto (409), o TikTok caído sin foto (502)
     */
    public Resumen resumen(int dias, boolean actualizar) {
        validar(dias);
        PerfilLeido leido = cache.perfil(actualizar);
        PerfilTiktok p = leido.perfil();
        Periodo periodo = periodo(dias);
        Cifras ahora = new Cifras(p.seguidores(), p.seguidos(), p.meGusta(), p.videos());

        List<TiktokFotoCuenta> fotos = fotosCuenta.findByOpenIdAndDiaBetweenOrderByDiaAsc(leido.openId(),
                periodo.desde(), periodo.hasta());
        List<PuntoSerie> serie = fotos.stream().filter(f -> f.getSeguidores() != null)
                .map(f -> new PuntoSerie(f.getDia(), f.getSeguidores())).toList();
        Cambio cambio = fotos.stream().findFirst()
                .filter(f -> f.getDia().isBefore(leido.dia()))
                .map(f -> new Cambio(f.getDia(), new Cifras(resta(ahora.seguidores(), f.getSeguidores()),
                        resta(ahora.seguidos(), f.getSeguidos()), resta(ahora.meGusta(), f.getMeGusta()),
                        resta(ahora.videos(), f.getVideos()))))
                .orElse(null);
        LocalDate datosDesde = fotosCuenta.findFirstByOpenIdOrderByDiaAsc(leido.openId())
                .map(TiktokFotoCuenta::getDia).orElse(null);

        return new Resumen(periodo, new Cuenta(p.usuario(), p.nombre(), p.foto(), p.seguidores()), ahora, cambio,
                datosDesde, serie, NO_DISPONIBLES, leido.generadoEn(), leido.copia(), leido.copiaMotivo());
    }

    /**
     * Los vídeos recientes de más a menos vistas, con las ganadas en el periodo (FR-009).
     *
     * @throws IllegalArgumentException si {@code dias} no es 7, 14 o 30 (400)
     * @throws FalloTiktok              como {@link #resumen}
     */
    public Videos videos(int dias, boolean actualizar) {
        validar(dias);
        VideosLeidos leidos = cache.videos(actualizar);
        Periodo periodo = periodo(dias);

        // La primera foto de cada vídeo dentro del periodo: vienen por día, de la más vieja a la más nueva.
        Map<String, TiktokFotoVideo> primeras = new HashMap<>();
        for (TiktokFotoVideo f : fotosVideo.findByOpenIdAndDiaBetweenOrderByDiaAsc(leidos.openId(), periodo.desde(),
                periodo.hasta())) {
            primeras.putIfAbsent(f.getVideoId(), f);
        }

        List<Video> lista = leidos.videos().stream()
                .map(v -> fila(v, primeras.get(v.id()), leidos.dia(), periodo.desde()))
                .sorted(Comparator.comparing(Video::vistas, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return new Videos(periodo, lista, leidos.generadoEn(), leidos.copia(), leidos.copiaMotivo());
    }

    public static void validar(int dias) {
        if (!PERIODOS.contains(dias)) {
            throw new IllegalArgumentException("El periodo tiene que ser de 7, 14 o 30 días.");
        }
    }

    private static Video fila(VideoTiktok v, TiktokFotoVideo primera, LocalDate diaAhora, LocalDate desde) {
        Long ganadas = primera != null && primera.getDia().isBefore(diaAhora) ? resta(v.vistas(), primera.getVistas())
                : null;
        Instant publicado = v.publicadoEn();
        boolean enPeriodo = publicado != null && !publicado.atZone(LIMA).toLocalDate().isBefore(desde);
        return new Video(v.id(), v.titulo(), publicado, v.duracionS(), v.enlace(), v.portada(), v.vistas(), v.meGusta(),
                v.comentarios(), v.compartidos(), ganadas, enPeriodo);
    }

    private Periodo periodo(int dias) {
        LocalDate hoy = LocalDate.now(reloj.withZone(LIMA));
        return new Periodo(dias, hoy.minusDays(dias), hoy);
    }

    /** {@code a - b}, o nulo si falta alguna: un dato que falta nunca pasa a ser 0. */
    private static Long resta(Long a, Long b) {
        return a == null || b == null ? null : a - b;
    }
}
