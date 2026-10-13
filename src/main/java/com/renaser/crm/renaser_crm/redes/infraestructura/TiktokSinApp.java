package com.renaser.crm.renaser_crm.redes.infraestructura;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;

/**
 * TikTok cuando no se puede usar (specs/007, research R5; FR-013): con {@code modo=apagado}, o con
 * {@code modo=tiktok} sin la app completa. Todo responde {@link FalloTiktok.SinApp} y nada sale a la red:
 * el CRM arranca igual y la consola dice «No disponible todavía».
 */
public class TiktokSinApp implements ImplementacionTiktok {

    /** El estado dice {@code app: FALTA} sin intentar nada (FR-013). */
    @Override
    public boolean disponible() {
        return false;
    }

    @Override
    public String urlAutorizacion(String state) {
        throw new FalloTiktok.SinApp();
    }

    @Override
    public TokensTiktok canjear(String codigo) {
        throw new FalloTiktok.SinApp();
    }

    @Override
    public TokensTiktok renovar(String renovacion) {
        throw new FalloTiktok.SinApp();
    }

    @Override
    public void retirar(String acceso) {
        throw new FalloTiktok.SinApp();
    }

    @Override
    public PerfilTiktok perfil(String acceso) {
        throw new FalloTiktok.SinApp();
    }

    @Override
    public PaginaVideos videos(String acceso, Long cursor, int maximo) {
        throw new FalloTiktok.SinApp();
    }
}
