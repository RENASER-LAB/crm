package com.renaser.crm.renaser_crm.grupos.aplicacion;

import com.renaser.crm.renaser_crm.grupos.dominio.AvanceDePublicacion;
import com.renaser.crm.renaser_crm.grupos.dominio.PublicacionDeGrupo;
import com.renaser.crm.renaser_crm.grupos.infraestructura.PublicacionesJdbc;
import com.renaser.crm.renaser_crm.shared.ports.PublicadorDeGrupos;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * El avance que el bot informa de una publicación (spec 044, G2, C-04): entregada, recordada, avisada al jefe, publicada o fallida.
 * <b>Idempotente</b> por {@code (publicación, estado)}: repetirlo no cambia nada y responde {@code YA_REGISTRADO}. La fila se bloquea
 * mientras se aplica, así que dos avisos a la vez no se pisan. Las reglas de qué cabe en cada estado son del dominio.
 */
@Service
public class RegistrarEstadoDePublicacion {

    private final PublicacionesJdbc repositorio;
    private final TransactionTemplate tx;

    public RegistrarEstadoDePublicacion(PublicacionesJdbc repositorio, PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.tx = new TransactionTemplate(transacciones);
    }

    public PublicadorDeGrupos.ResultadoDeEstado registrar(UUID id, String estado, Instant ocurrioEn, String publicadaPor) {
        AvanceDePublicacion avance = AvanceDePublicacion.de(estado);
        return tx.execute(t -> {
            PublicacionDeGrupo actual = repositorio.buscarBloqueando(id).orElseThrow(() -> new PublicadorDeGrupos.PublicacionNoExiste(id));
            PublicacionDeGrupo nueva;
            try {
                nueva = actual.avanzar(avance, ocurrioEn, publicadaPor).orElse(null);
            } catch (PublicacionDeGrupo.TransicionInvalida e) {
                throw new PublicadorDeGrupos.TransicionInvalida(e.getMessage());
            }
            if (nueva == null) {
                return PublicadorDeGrupos.ResultadoDeEstado.YA_REGISTRADO;
            }
            repositorio.actualizar(nueva, actual.revision());
            return PublicadorDeGrupos.ResultadoDeEstado.APLICADO;
        });
    }
}
