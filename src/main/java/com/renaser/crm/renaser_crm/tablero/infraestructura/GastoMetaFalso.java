package com.renaser.crm.renaser_crm.tablero.infraestructura;

import com.renaser.crm.renaser_crm.tablero.aplicacion.LecturaDeGastoMeta;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** La lectura de gasto de {@code dev} y las pruebas: sin red. Devuelve lo que una prueba le programe y, por defecto, nada. */
public class GastoMetaFalso implements LecturaDeGastoMeta {

    private final AtomicReference<Resultado> respuesta = new AtomicReference<>(new Resultado(true, null, List.of()));

    public void programar(Resultado r) {
        respuesta.set(r);
    }

    @Override
    public Resultado leer(String idExternoCuenta, LocalDate desde, LocalDate hasta) {
        return respuesta.get();
    }
}
