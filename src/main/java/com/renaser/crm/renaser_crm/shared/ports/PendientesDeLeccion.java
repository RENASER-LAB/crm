package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.UUID;

/**
 * Las lecciones de audio que esperan a que la persona responda (spec 044, G5, FR-21). Con la ventana de 24 h cerrada solo sale la plantilla de
 * aviso; el audio queda pendiente y se entrega como mensaje libre cuando la persona escribe. Lo implementa {@code leccion}; lo usan
 * {@code scheduling} (al dejar el pendiente) y {@code conversationclient} (cuando el bot avisa que la persona respondió).
 */
public interface PendientesDeLeccion {

    /** Deja el audio de esa lección esperando a esa persona. Repetirlo no duplica. */
    void dejar(UUID asistenteId, UUID eventoId, int orden, Instant desde);

    /** El bot avisa que la persona respondió: entrega ya sus pendientes, una sola vez cada uno. @return cuántos entregó */
    int entregar(UUID cuentaId, String telefonoE164);
}
