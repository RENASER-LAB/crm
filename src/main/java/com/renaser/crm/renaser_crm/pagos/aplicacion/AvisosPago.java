package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Instant;
import java.util.UUID;

/** El registro crudo de cada aviso: primero se guarda, después se procesa. */
public interface AvisosPago {

    /** @return {@code false} si ese aviso ya había llegado (mismo proveedor e id): no se procesa otra vez */
    boolean registrar(String proveedor, UUID cuentaCobroId, String idAviso, String cuerpo, Instant ahora);

    void anotarResultado(String proveedor, String idAviso, String resultado, UUID ordenId);
}
