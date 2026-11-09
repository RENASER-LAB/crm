package com.renaser.crm.renaser_crm.marcas.infraestructura;

import com.renaser.crm.renaser_crm.marcas.aplicacion.MarcasProperties;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta;
import java.util.List;

/**
 * El portafolio de mentira para dev y pruebas: no llama a nadie. Tiene cuentas propias de Renaser Lab y cuentas que comparte
 * Kelin Merma. Con {@code renaser.marcas.meta.falso-permiso-faltante} (en dev y en las pruebas vale {@code ads_read}) los
 * bordes de cuentas compartidas que piden ese permiso salen «sin permiso», para ver el aviso de la consola.
 */
public class PortafolioMetaFalso implements PortafolioMeta {

    private static final String DUENO = "Kelin Merma";

    private final MarcasProperties.Meta meta;

    public PortafolioMetaFalso(MarcasProperties.Meta meta) {
        this.meta = meta;
    }

    @Override
    public String idPortafolio() {
        return meta.portafolioId();
    }

    @Override
    public boolean configurado() {
        return true;
    }

    @Override
    public Lectura leer(Borde borde) {
        if (!meta.falsoPermisoFaltante().isEmpty() && borde.compartido() && meta.falsoPermisoFaltante().equals(borde.permiso())) {
            return new Lectura(borde, Estado.PERMISO_FALTANTE, List.of(), borde.permiso(), 0,
                    "Falta el permiso " + borde.permiso() + " en la app de Meta.");
        }
        return Lectura.completa(borde, switch (borde) {
            case PAGINAS_PROPIAS -> List.of(
                    new Activo(Tipo.PAGINA_FACEBOOK, "100000000000001", "Paraíso Renaser", null, null, false, null),
                    new Activo(Tipo.INSTAGRAM, "170000000000001", "Paraíso Renaser", "paraisorenaser", "100000000000001", false, null),
                    new Activo(Tipo.PAGINA_FACEBOOK, "100000000000002", "Escuela Renaser", null, null, false, null),
                    new Activo(Tipo.INSTAGRAM, "170000000000002", "Escuela Renaser", "escuelarenaser", "100000000000002", false, null));
            case PAGINAS_COMPARTIDAS -> List.of(
                    new Activo(Tipo.PAGINA_FACEBOOK, "100000000000003", "Kelin Merma", null, null, true, DUENO),
                    new Activo(Tipo.INSTAGRAM, "170000000000003", "Kelin Merma", "kelinmerma", "100000000000003", true, DUENO));
            case WHATSAPP_PROPIAS -> List.of(
                    new Activo(Tipo.NUMERO_WHATSAPP, "110000000000001", "Renaser", "+51 999 000 111", null, false, null));
            case WHATSAPP_COMPARTIDAS -> List.of();
            case ANUNCIOS_PROPIOS -> List.of(
                    new Activo(Tipo.CUENTA_ANUNCIOS, "act_900000000001", "Renaser Lab - anuncios", null, null, false, null));
            case ANUNCIOS_COMPARTIDOS -> List.of(
                    new Activo(Tipo.CUENTA_ANUNCIOS, "act_900000000002", "Kelin Merma - anuncios", null, null, true, DUENO));
        });
    }
}
