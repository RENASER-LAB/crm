package com.renaser.crm.renaser_crm.whatsapp.fake;

import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;

/**
 * ChannelPolicy falso para el perfil de desarrollo: ventana abierta, plantillas aprobadas,
 * tier sin límite.
 *
 * <p>Sirve para desarrollar sin Meta. <b>No se usa en producción</b>: ahí manda
 * {@code PersistentChannelPolicy}, que consulta el estado real de aprobación y no inventa
 * que una plantilla está aprobada.
 */
public class FakeChannelPolicy implements ChannelPolicy {

    @Override
    public boolean ventanaAbierta(UUID conversacionId) {
        return true;
    }

    @Override
    public boolean ventanaAbiertaPorTelefono(String telefonoE164) {
        return true;
    }

    @Override
    public EstadoPlantilla estadoDe(String plantilla) {
        return EstadoPlantilla.APROBADA;
    }

    @Override
    public boolean tierPermite(int destinatariosHoy) {
        return true;
    }
}
