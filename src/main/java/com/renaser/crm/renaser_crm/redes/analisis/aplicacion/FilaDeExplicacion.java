package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.UUID;

import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;

/** Una explicación tal como queda guardada ({@code analisis_explicacion}). {@code resultado} y {@code pedido} son JSON. */
public record FilaDeExplicacion(UUID id, Red red, String cuentaId, Formato formato, Dias dias, EstadoExplicacion estado,
                                String huella, String resultado, String motivo, int publicaciones, int imagenesVistas,
                                String pedido, String proveedor, String modelo, Instant creadaEn, Instant generadaEn) {
}
