package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.landingclient.GeneradorLandingsFalso;
import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Cómo sube el generador de landings de mentira (dev y pruebas) su página a una landing: como una versión
 * nueva, igual que una subida desde la consola. Vive aquí para que {@code landingclient} no dependa de
 * {@code campanas}.
 */
@Component
public class SubidaDeLandingFalsa implements GeneradorLandingsFalso.Subida {

    private final GestionVariantes variantes;

    public SubidaDeLandingFalsa(@Lazy GestionVariantes variantes) {
        this.variantes = variantes;
    }

    @Override
    public void subir(UUID varianteId, String nombreArchivo, byte[] html) {
        variantes.subirVersion(varianteId, nombreArchivo, html);
    }
}
