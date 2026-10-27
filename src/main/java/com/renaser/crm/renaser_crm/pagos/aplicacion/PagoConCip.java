package com.renaser.crm.renaser_crm.pagos.aplicacion;

import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;

/**
 * Lo opcional de una pasarela que cobra con un CIP (PagoEfectivo): la persona paga un código desde la banca por
 * internet, la app o un agente de cualquier banco, y la pasarela avisa cuando lo recibe (specs/022).
 */
public interface PagoConCip {

    /** Pide el CIP de una orden. Idempotente por código de orden en lo que la pasarela permita. */
    CipCreado crearCip(SolicitudCip solicitud);

    /** @param nombre y correo los pide la pasarela para el CIP; son los de la persona inscrita */
    record SolicitudCip(CodigoOrden codigo, Dinero importe, java.time.Instant venceEn, CuentaCobro cuenta, String nombre,
                        String correo) {
    }

    /** @param cip el número que la persona escribe en su banca; {@code instruccion} ya trae el texto para ella */
    record CipCreado(String cip, Instruccion instruccion) {
    }
}
