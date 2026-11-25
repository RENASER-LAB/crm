package com.renaser.crm.renaser_crm.clientes.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * La marca «Cliente» de una persona (su teléfono E.164) en una marca, por programa. Repetir persona, marca y programa actualiza la misma fila.
 * Quitarla deja a la persona como lead y no borra nada más. Un reembolso nunca la quita sin una acción humana.
 *
 * @param campanaId la campaña cuyo pago la marcó (origen {@code PAGO}); nulo en los demás
 */
public record ClienteDeMarca(UUID id, UUID marcaId, String telefono, String programa, LocalDate compradoEn, String nota,
                             OrigenDeCliente origen, UUID campanaId, String creadoPor, Instant creadaEn, Instant actualizadaEn) {

    public static final int PROGRAMA_MAXIMO = 120;
    public static final int NOTA_MAXIMA = 200;
}
