package com.renaser.crm.renaser_crm.grupos.aplicacion;

import com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion;
import com.renaser.crm.renaser_crm.grupos.dominio.PublicacionDeGrupo;
import com.renaser.crm.renaser_crm.grupos.infraestructura.PublicacionesJdbc;
import com.renaser.crm.renaser_crm.shared.Variantes;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.PublicadorDeGrupos;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo vencido que el publicador del bot atiende (spec 044, G2, C-04) y la fachada del puerto {@link PublicadorDeGrupos}.
 *
 * <p>Solo entrega publicaciones de campañas con el interruptor encendido, con su administradora (el teléfono solo viaja aquí), la
 * redacción elegida <b>estable</b> (la misma para la misma publicación, G9), el enlace firmado del archivo y los minutos de la marca.
 * Una programada cuya administradora ya no está pasa a {@code SIN_ADMIN} y no se entrega.
 */
@Service
public class PublicacionesVencidas implements PublicadorDeGrupos {

    /** Lo que Meta tarda en bajar el archivo: el enlace vale una hora desde que el bot lo pide. */
    static final Duration VIGENCIA_ENLACE = Duration.ofHours(1);

    private final PublicacionesJdbc repositorio;
    private final ObjectProvider<EnlacesDeArchivos> enlaces;
    private final RegistrarEstadoDePublicacion registrador;
    private final Clock reloj;

    public PublicacionesVencidas(PublicacionesJdbc repositorio, ObjectProvider<EnlacesDeArchivos> enlaces,
                                 RegistrarEstadoDePublicacion registrador, Clock reloj) {
        this.repositorio = repositorio;
        this.enlaces = enlaces;
        this.registrador = registrador;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public List<Vencida> vencidas(Instant hasta) {
        List<Vencida> vencidas = new ArrayList<>();
        for (PublicacionDeGrupo p : repositorio.vencidas(hasta)) {
            var admins = repositorio.administradores(p.grupoId()).stream().filter(PublicacionesJdbc.Admin::activo).toList();
            if (admins.stream().noneMatch(a -> a.puesto() == 1)) {
                if (p.estado() == EstadoDePublicacion.PROGRAMADA) {
                    sinAdmin(p);
                }
                continue;
            }
            vencidas.add(armar(p, admins));
        }
        return vencidas;
    }

    @Override
    public ResultadoDeEstado registrarEstado(UUID publicacionId, String estado, Instant ocurrioEn, String publicadaPor) {
        return registrador.registrar(publicacionId, estado, ocurrioEn, publicadaPor);
    }

    private void sinAdmin(PublicacionDeGrupo p) {
        repositorio.actualizar(new PublicacionDeGrupo(p.id(), p.campanaId(), p.grupoId(), p.programadaPara(), p.tipo(), p.redacciones(),
                p.materialId(), EstadoDePublicacion.SIN_ADMIN, p.entregadaEn(), p.recordadaEn(), p.avisadaJefeEn(), p.publicadaEn(),
                p.publicadaPor(), p.creadaPor(), p.revision() + 1), p.revision());
    }

    private Vencida armar(PublicacionDeGrupo p, List<PublicacionesJdbc.Admin> admins) {
        var campana = repositorio.campana(p.campanaId()).orElseThrow();
        int[] minutos = repositorio.minutosDeLaMarca(campana.marcaId());
        String[] archivo = p.materialId() == null ? null : repositorio.archivoDeMaterial(p.materialId()).orElse(null);
        String enlace = archivo == null ? null : enlaces.getIfAvailable() == null ? null
                : enlaces.getObject().enlace(archivo[0], archivo[1], reloj.instant().plus(VIGENCIA_ENLACE));
        return new Vencida(p.id(), p.campanaId(), campana.marcaId(), p.grupoId(), repositorio.nombreDelGrupo(p.grupoId()),
                p.estado().name(), p.programadaPara(), p.tipo().name(), Variantes.elegir(p.redacciones(), p.id().toString()),
                enlace, archivo == null ? null : archivo[1], p.entregadaEn(), p.recordadaEn(), p.avisadaJefeEn(), minutos[0], minutos[1],
                admins.stream().map(a -> new Administrador(a.puesto(), a.nombre(), a.telefono())).toList());
    }
}
