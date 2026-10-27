package com.renaser.crm.renaser_crm.pagos.aplicacion;

import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;

/**
 * Lo opcional de una pasarela que cobra con Yape sin enlace: la persona da su celular y el código de 6 dígitos que
 * genera en su app, y la pasarela aprueba o rechaza en el momento (specs/022). Es síncrono: no hay aviso que esperar.
 *
 * <p>El código de aprobación es sensible: viaja en {@link SolicitudYape} solo hasta la pasarela, nunca se guarda ni se
 * escribe en un log (su {@code toString} lo oculta).
 */
public interface PagoConYape {

    ResultadoYape pagar(SolicitudYape solicitud);

    /** @param intento 1, 2, 3…: forma parte del número de compra, que la pasarela exige único por intento */
    record SolicitudYape(CodigoOrden codigo, Dinero importe, int intento, CuentaCobro cuenta, String celular,
                         String codigoAprobacion) {
        @Override
        public String toString() {
            return "SolicitudYape[orden=" + codigo + ", intento=" + intento + ", celular=***, codigo=******]";
        }
    }

    sealed interface ResultadoYape {
        /** La pasarela cobró: el aviso de pago se aplica igual que uno por webhook. */
        record Aprobado(AvisoPago aviso) implements ResultadoYape {
        }

        /** No se cobró nada; {@code texto} es lo que se le dice a la persona. */
        record Rechazado(String texto, Motivo motivo) implements ResultadoYape {
        }

        /** No se sabe si se cobró (la pasarela no respondió a tiempo): no se repite solo; lo ve una persona del equipo. */
        record Incierto(String texto) implements ResultadoYape {
        }
    }

    enum Motivo {
        /** El código o el celular están mal o venció: se puede probar con otro. */
        CODIGO,
        /** La cuenta de Yape no puede pagar esto (inactiva, límite, bloqueada): otro código no ayuda, otro medio sí. */
        CUENTA,
        /** El comercio no tiene Yape activo o la pasarela falló: ofrecer otro medio. */
        NO_DISPONIBLE
    }
}
