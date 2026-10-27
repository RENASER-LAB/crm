package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;

/**
 * Lo único que el núcleo necesita de una pasarela. Conectar Niubiz, BCP, Culqi o Izipay es escribir una clase que
 * implemente esto, registrarla como bean y pasar {@code ContratoProveedorPagoTest}: nada más del módulo cambia.
 *
 * <p>Solo lo que todas pueden hacer. Lo opcional (reembolsar desde el CRM, por ejemplo) irá en otra interfaz.
 */
public interface ProveedorPago {

    /** El que se guarda en {@code cuenta_cobro.proveedor} y va en la URL del webhook. En mayúsculas. */
    String codigo();

    /** Pide a la pasarela el cobro de una orden y devuelve cómo paga la persona. Idempotente por código de orden. */
    CobroCreado crearCobro(SolicitudCobro solicitud);

    /**
     * Verifica la firma del aviso con las credenciales de la cuenta y lo traduce al formato del núcleo.
     *
     * @throws FirmaInvalida si no viene de la pasarela: no se procesa ni se guarda
     * @throws SinEfecto     si es auténtico pero no cambia nada para el CRM (un enlace que venció, por ejemplo): se
     *                       responde bien a la pasarela y no se guarda
     */
    AvisoPago leerAviso(AvisoCrudo crudo, CuentaCobro cuenta) throws FirmaInvalida, SinEfecto;

    /** Lo que la pasarela sabe hoy de ese cobro, para no depender solo del webhook. Vacío si sigue pendiente. */
    Optional<AvisoPago> consultar(String referencia, CuentaCobro cuenta);

    /**
     * Devuelve el dinero de una orden ya pagada (anulación o reversa del pago). Es la red de seguridad para un pago que
     * llega cuando ya no hay cupo (specs/023): la pasarela devuelve a la persona lo que pagó.
     *
     * @throws DevolucionNoDisponible si esa pasarela no tiene una API documentada para devolver ese método de pago:
     *                                la devolución se hace entonces a mano desde el panel de la pasarela
     */
    void devolver(OrdenPago orden, CuentaCobro cuenta, String motivo);

    /** Esa pasarela no sabe devolver ese método de pago por API. El mensaje dice qué hacer. */
    class DevolucionNoDisponible extends RuntimeException {
        public DevolucionNoDisponible(String mensaje) {
            super(mensaje);
        }
    }

    record SolicitudCobro(CodigoOrden codigo, Dinero importe, Instant venceEn, CuentaCobro cuenta) {
    }

    record CobroCreado(String referencia, Instruccion instruccion) {
    }

    /** El aviso tal como llegó por HTTP: cabeceras en minúsculas y el cuerpo sin tocar (la firma va sobre los bytes). */
    record AvisoCrudo(Map<String, String> cabeceras, byte[] cuerpo) {
    }

    class FirmaInvalida extends Exception {
        public FirmaInvalida(String motivo) {
            super(motivo);
        }
    }

    /** Un aviso auténtico que no hay nada que aplicar: la pasarela no tiene que reintentarlo. */
    class SinEfecto extends Exception {
        public SinEfecto(String motivo) {
            super(motivo);
        }
    }
}
