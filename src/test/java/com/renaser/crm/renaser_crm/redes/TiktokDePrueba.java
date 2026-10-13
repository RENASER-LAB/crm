package com.renaser.crm.renaser_crm.redes;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;
import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokConexionRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * Un TikTok de prueba para las pruebas de integración de la 007 (T024–T036): el {@link TiktokFalso} de la
 * aplicación por debajo, más lo que el falso no sabe hacer:
 * <ul>
 *   <li>contar las renovaciones y hacerlas lentas, para ver que dos lecturas a la vez renuevan una vez;</li>
 *   <li>que una lectura falle con un {@link FalloTiktok} elegido (p. ej. {@code scope_not_authorized});</li>
 *   <li>un perfil sin cifras, para ver que un dato que falta se guarda nulo.</li>
 * </ul>
 */
class TiktokDePrueba implements ImplementacionTiktok {

    final TiktokFalso falso;
    final AtomicInteger canjes = new AtomicInteger();
    final AtomicInteger renovaciones = new AtomicInteger();
    volatile long esperaAlRenovarMs;
    volatile FalloTiktok falloEnLecturas;
    volatile boolean perfilSinCifras;

    TiktokDePrueba(TiktokFalso falso) {
        this.falso = falso;
    }

    /** Un {@link ConexionesTiktok} que habla con este TikTok, con todo lo demás de la aplicación. */
    ConexionesTiktok conexiones(TiktokConexionRepository conexiones, TiktokFotoCuentaRepository fotos,
                                CifradoDeTokens cifrado, EstadosDeVuelta estados, AuditoriaService auditoria,
                                TiktokProperties propiedades, PlatformTransactionManager transacciones, Clock reloj) {
        return new ConexionesTiktok(this, this, conexiones, fotos, cifrado, estados, auditoria, propiedades,
                transacciones, reloj);
    }

    /** El {@code state} de una URL de autorización (la del falso es la propia vuelta). */
    static String stateDe(String urlAutorizacion) {
        return UriComponentsBuilder.fromUriString(urlAutorizacion).build().getQueryParams().getFirst("state");
    }

    /** Los {@code scopes} de una URL de autorización del falso, ya decodificados. */
    static String scopesDe(String urlAutorizacion) {
        return URLDecoder.decode(UriComponentsBuilder.fromUriString(urlAutorizacion).build().getQueryParams()
                .getFirst("scopes"), StandardCharsets.UTF_8);
    }

    @Override
    public String urlAutorizacion(String state) {
        return falso.urlAutorizacion(state);
    }

    @Override
    public TokensTiktok canjear(String codigo) {
        canjes.incrementAndGet();
        return falso.canjear(codigo);
    }

    @Override
    public TokensTiktok renovar(String renovacion) {
        renovaciones.incrementAndGet();
        if (esperaAlRenovarMs > 0) {
            try {
                Thread.sleep(esperaAlRenovarMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return falso.renovar(renovacion);
    }

    @Override
    public void retirar(String acceso) {
        falso.retirar(acceso);
    }

    @Override
    public PerfilTiktok perfil(String acceso) {
        if (falloEnLecturas != null) throw falloEnLecturas;
        PerfilTiktok perfil = falso.perfil(acceso);
        return perfilSinCifras ? new PerfilTiktok(perfil.openId(), perfil.usuario(), perfil.nombre(), null, null, null,
                null, null) : perfil;
    }

    @Override
    public PaginaVideos videos(String acceso, Long cursor, int maximo) {
        if (falloEnLecturas != null) throw falloEnLecturas;
        return falso.videos(acceso, cursor, maximo);
    }
}
