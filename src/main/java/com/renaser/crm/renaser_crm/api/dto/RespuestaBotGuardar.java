package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Cuerpo de {@code POST} y {@code PUT} de una respuesta. {@code eventoId} solo cuenta al crear (una
 * respuesta no se muda de evento); {@code activo} null: al crear, activa; al editar, como estaba.
 * {@code inicio} null: al crear, no es entrada de flujo; al editar, como estaba (una consola vieja
 * que no lo conoce no lo apaga).
 *
 * @param campanaId solo al crear: la respuesta es de la ruta de esa campaña, y su evento lo fija el
 *                  backend (el de la campaña). null: como siempre (V17)
 */
public record RespuestaBotGuardar(UUID eventoId, String titulo, List<String> disparadores, String texto,
                                  List<BotonBot> botones, Boolean activo, Boolean inicio, UUID campanaId) {

    public RespuestaBotGuardar(UUID eventoId, String titulo, List<String> disparadores, String texto,
                               List<BotonBot> botones, Boolean activo, Boolean inicio) {
        this(eventoId, titulo, disparadores, texto, botones, activo, inicio, null);
    }
}
