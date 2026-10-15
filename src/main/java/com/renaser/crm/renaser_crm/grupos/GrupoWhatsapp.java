package com.renaser.crm.renaser_crm.grupos;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Un grupo de {@code crm.grupo_whatsapp}.
 *
 * @param ciudades      las que cubre, normalizadas (para comparar)
 * @param ciudadesTexto las mismas como las escribió el equipo (para mostrar)
 * @param revision      sube en cada cambio; el feed publica el catálogo vigente
 */
public record GrupoWhatsapp(UUID id, String nombre, String enlace, List<String> ciudades, List<String> ciudadesTexto,
                            boolean fueraDelPeru, boolean activo, long revision, String creadoPor, Instant creadoEn,
                            Instant actualizadoEn) {

    public GrupoWhatsapp {
        ciudades = List.copyOf(ciudades);
        ciudadesTexto = List.copyOf(ciudadesTexto);
    }

    boolean mismoContenido(String otroNombre, String otroEnlace, List<String> otrasCiudadesTexto, boolean otroFuera) {
        return nombre.equals(otroNombre) && enlace.equals(otroEnlace) && ciudadesTexto.equals(otrasCiudadesTexto)
                && fueraDelPeru == otroFuera;
    }
}
