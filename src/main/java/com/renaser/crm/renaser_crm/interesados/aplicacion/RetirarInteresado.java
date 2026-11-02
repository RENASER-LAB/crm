package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code DELETE /api/interesados/{clave}}: la persona desmarcó la casilla. Se retira todo lo de esa visita que todavía
 * no se ofreció; lo ya ofrecido, inscrito o descartado se queda como está. Una clave que no existe no es un error.
 */
@Service
public class RetirarInteresado {

    private static final String ACTOR = "landing";

    private final RepositorioInteresados repositorio;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public RetirarInteresado(RepositorioInteresados repositorio, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public int retirar(String clave) {
        Instant ahora = reloj.instant();
        List<Interesado> esperando = repositorio.porClave(clave).stream()
                .filter(i -> i.estado() == EstadoInteresado.ESPERANDO).toList();
        int retirados = repositorio.cambiar(esperando.stream().map(Interesado::id).toList(),
                EstadoInteresado.ESPERANDO, EstadoInteresado.RETIRADO, "casilla_desmarcada", ahora);
        esperando.forEach(i -> auditoria.registrarConClave(ACTOR, Acciones.INTERESADO_RETIRADO, "INTERESADO", i.id(),
                Telefonos.huella(i.telefono()), "casilla_desmarcada", "{\"evento_id\":\"" + i.eventoId() + "\"}"));
        return retirados;
    }
}
