package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * La revisión del catálogo crece sin saltos hacia atrás (specs/014, contrato del catálogo): cada cambio de una
 * cuenta o de una regla toma {@code máxima + 1}. Los cambios de catálogo se serializan aquí, en una
 * transacción cada uno; el CRM corre en una sola instancia (el portero lee con {@code desde=<revisión>}).
 */
@Component
public class Revisiones {

    private final Object cerrojo = new Object();
    private final TransactionTemplate tx;
    private final RepositorioRedes repositorio;

    public Revisiones(RepositorioRedes repositorio, PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.tx = new TransactionTemplate(transacciones);
    }

    /** Ejecuta {@code cambio} en una transacción, a solas, con la revisión que le toca. */
    public <T> T cambio(java.util.function.Function<Long, T> cambio) {
        synchronized (cerrojo) {
            return tx.execute(estado -> cambio.apply(repositorio.revisionMaxima() + 1));
        }
    }

    public <T> T enTransaccion(Supplier<T> trabajo) {
        return tx.execute(estado -> trabajo.get());
    }
}
