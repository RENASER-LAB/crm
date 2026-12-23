package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.UUID;

/**
 * El enlace con el que WhatsApp baja un archivo mandado desde el chat (spec 053). Lleva solo el id: nadie puede cambiarlo por otro ni alargarle la
 * vida sin la firma. Lo implementa el mismo firmador que la bienvenida, con el mismo secreto.
 */
public interface EnlacesDelChat {

    String enlace(UUID archivo, Instant vence);

    /** Vale si la firma coincide y todavía no venció. */
    boolean valido(UUID archivo, long exp, String firma);
}
