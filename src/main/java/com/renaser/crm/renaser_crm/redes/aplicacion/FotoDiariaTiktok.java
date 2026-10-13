package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.renaser.crm.renaser_crm.redes.TiktokProperties;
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
 * La foto diaria de la cuenta de TikTok y de sus vídeos recientes (specs/007, T035 y T036, research R6;
 * FR-007): TikTok solo da las cifras de ahora, así que la evolución sale de aquí.
 *
 * <ul>
 *   <li>{@link #tomar()}: con la conexión {@code ACTIVA}, lee el perfil y los 40 vídeos más recientes y guarda
 *       la foto de hoy (día de Lima) de la cuenta y de cada vídeo, y pone al día {@code redes_tiktok_video}, en
 *       una transacción. Repetirla el mismo día la sustituye. Una cifra que TikTok no dio se guarda nula.</li>
 *   <li>{@link #tomarSiFalta()}: lo mismo, solo si no hay foto de hoy y hay una conexión {@code ACTIVA}. Es lo
 *       que hace la tarea programada y la vuelta al conectar. Nunca lanza.</li>
 *   <li>La tarea corre con {@code renaser.redes.tiktok.foto-cron} en la hora de Lima: por defecto cada hora de
 *       06:00 a 23:00 (decisión del dueño), así la de las 06:00 es la buena y las demás, reintentos. {@code -}
 *       la apaga (pruebas).</li>
 * </ul>
 *
 * <p>Las fotos no cuelgan de la conexión: van por {@code open_id} y se conservan al desconectar.
 */
@Service
public class FotoDiariaTiktok {

    private static final Logger log = LoggerFactory.getLogger(FotoDiariaTiktok.class);

    static final ZoneId LIMA = ZoneId.of("America/Lima");

    /** Lo que hizo {@link #tomarSiFalta()}. */
    public enum Resultado { TOMADA, YA_HABIA, SIN_CONEXION, FALLO }

    private final ConexionesTiktok conexiones;
    private final TiktokConexionRepository repositorioConexiones;
    private final TiktokFotoCuentaRepository fotosCuenta;
    private final TiktokFotoVideoRepository fotosVideo;
    private final TiktokVideoRepository videos;
    private final TransactionTemplate transaccion;
    private final Clock reloj;

    public FotoDiariaTiktok(ConexionesTiktok conexiones, TiktokConexionRepository repositorioConexiones,
                            TiktokFotoCuentaRepository fotosCuenta, TiktokFotoVideoRepository fotosVideo,
                            TiktokVideoRepository videos, PlatformTransactionManager transacciones, Clock reloj) {
        this.conexiones = conexiones;
        this.repositorioConexiones = repositorioConexiones;
        this.fotosCuenta = fotosCuenta;
        this.fotosVideo = fotosVideo;
        this.videos = videos;
        this.transaccion = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    /**
     * La expresión del {@code cron}: {@code deploy/compose.yaml} manda la variable vacía cuando el {@code .env}
     * no la tiene, y Spring no arranca con un {@code cron} vacío. Vacío vale el de por defecto, como en
     * {@link TiktokProperties}.
     */
    public static String cron(String configurado) {
        return configurado == null || configurado.isBlank() ? TiktokProperties.FOTO_CRON_POR_DEFECTO : configurado.strip();
    }

    @Scheduled(cron = "#{T(com.renaser.crm.renaser_crm.redes.aplicacion.FotoDiariaTiktok)"
            + ".cron(environment.getProperty('renaser.redes.tiktok.foto-cron'))}", zone = "America/Lima")
    public void programada() {
        Resultado resultado = tomarSiFalta();
        if (resultado == Resultado.TOMADA || resultado == Resultado.FALLO) {
            log.info("redes.tiktok.foto programada resultado={}", resultado);
        }
    }

    /** La foto de hoy, si falta y hay conexión {@code ACTIVA}. Nunca lanza: un fallo se reintenta en una hora. */
    public Resultado tomarSiFalta() {
        TiktokConexion conexion;
        try {
            conexion = conexiones.activa();
        } catch (FalloTiktok e) {
            return Resultado.SIN_CONEXION;
        }
        if (fotosCuenta.existsByOpenIdAndDia(conexion.getOpenId(), hoy())) return Resultado.YA_HABIA;
        try {
            tomar();
            return Resultado.TOMADA;
        } catch (FalloTiktok e) {
            log.warn("redes.tiktok.foto no se pudo tomar: {}{}{}", e.codigo(),
                    e.codigoTiktok() == null ? "" : ", TikTok: " + e.codigoTiktok(),
                    e.logId() == null ? "" : ", log_id " + e.logId());
            return Resultado.FALLO;
        }
    }

    /**
     * Toma (o sustituye) la foto de hoy. Renueva antes el permiso si hace falta.
     *
     * @return el día de la foto
     * @throws FalloTiktok si no hay conexión {@code ACTIVA} o TikTok falla
     */
    public LocalDate tomar() {
        TiktokConexion conexion = conexiones.activa();
        String openId = conexion.getOpenId();
        PerfilTiktok perfil = conexiones.leerPerfil();
        List<VideoTiktok> recientes = conexiones.leerVideos();
        LocalDate hoy = hoy();
        Instant ahora = reloj.instant();

        transaccion.executeWithoutResult(_ -> {
            fotosCuenta.save(new TiktokFotoCuenta(openId, hoy, perfil.seguidores(), perfil.seguidos(), perfil.meGusta(),
                    perfil.videos(), perfil.usuario(), perfil.nombre(), ahora));
            for (VideoTiktok v : recientes) {
                if (v.id() == null || v.id().isBlank()) continue;
                TiktokVideo video = videos.findById(new TiktokVideo.Clave(openId, v.id()))
                        .orElseGet(() -> new TiktokVideo(openId, v.id(), v.publicadoEn(), v.titulo(), v.duracionS(),
                                v.enlace(), ahora));
                video.actualizar(v.publicadoEn(), v.titulo(), v.duracionS(), v.enlace(), ahora);
                videos.save(video);
                fotosVideo.save(new TiktokFotoVideo(openId, v.id(), hoy, v.vistas(), v.meGusta(), v.comentarios(),
                        v.compartidos(), ahora));
            }
            // El nombre de la cuenta, al día: lo enseña el estado aunque TikTok no responda.
            repositorioConexiones.findById(conexion.getId()).ifPresent(c -> {
                c.ponerCuenta(perfil.usuario() != null ? perfil.usuario() : c.getUsuario(),
                        perfil.nombre() != null ? perfil.nombre() : c.getNombre());
                repositorioConexiones.save(c);
            });
        });
        log.info("redes.tiktok.foto dia={} videos={}", hoy, recientes.size());
        return hoy;
    }

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(LIMA));
    }
}
