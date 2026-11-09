package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.Consentimiento;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import com.renaser.crm.renaser_crm.interesados.dominio.InteresMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.dominio.ReglasDeInteres;
import com.renaser.crm.renaser_crm.interesados.dominio.ReglasDeInteres.Cierre;
import com.renaser.crm.renaser_crm.interesados.dominio.ReglasDeInteres.Hechos;
import com.renaser.crm.renaser_crm.interesados.dominio.ReglasDeInteres.Oferta;
import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos.CampanaInfo;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos.DiaInfo;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos.EventoInfo;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados.Candidato;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot.EventoOfrecido;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lo que hace el programador cada minuto con los que esperan: a quien ya terminó de llenar formularios (regla 2) le
 * aplica {@link ReglasDeInteres}, cierra los interesados que ya no hacen falta y deja escrito un mensaje
 * {@code PENDIENTE} por número. No habla con el bot: eso es de {@link EnviarMensajesDeInteres}, fuera de la transacción.
 */
@Service
public class DecidirMensajesDeInteres {

    private final RepositorioInteresados repositorio;
    private final CatalogoDeEventos catalogo;
    private final InteresadosProperties propiedades;
    private final AuditoriaService auditoria;
    private final TransactionTemplate transaccion;

    public DecidirMensajesDeInteres(RepositorioInteresados repositorio, CatalogoDeEventos catalogo,
                                    InteresadosProperties propiedades, AuditoriaService auditoria,
                                    PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.catalogo = catalogo;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** @return cuántos mensajes quedaron pendientes de enviar */
    public int decidir(Instant ahora) {
        int nuevos = 0;
        for (Candidato c : repositorio.candidatos(propiedades.lote())) {
            if (ReglasDeInteres.terminoDeLlenar(c.ultimaActividad(), ahora, propiedades.plazo())) {
                Integer creados = transaccion.execute(s -> decidirDe(c.telefono(), ahora));
                nuevos += creados == null ? 0 : creados;
            }
        }
        return nuevos;
    }

    private int decidirDe(String telefono, Instant ahora) {
        List<Interesado> filas = repositorio.esperandoSinMensaje(telefono);
        List<Hechos> hechos = filas.stream().map(i -> hechosDe(i, ahora)).toList();
        Instant desde = ahora.minus(propiedades.tope());
        ReglasDeInteres.Decision decision = ReglasDeInteres.decidir(hechos, catalogo.telefonoSuprimido(telefono),
                cuenta -> repositorio.hayMensajeDesde(telefono, cuenta, desde));
        decision.cierres().forEach(c -> cerrar(c, filas, ahora));
        decision.ofertas().forEach(o -> pedirMensaje(telefono, o, ahora));
        return decision.ofertas().size();
    }

    private Hechos hechosDe(Interesado i, Instant ahora) {
        EventoInfo evento = catalogo.porId(i.eventoId()).orElseThrow();
        List<DiaInfo> abiertos = catalogo.diasAbiertos(evento, ahora);
        CampanaInfo campana = catalogo.campana(evento.id(), i.campanaCodigo()).orElse(null);
        return new Hechos(i, evento.nombre(), catalogo.esAsistente(i.telefono(), evento.id()),
                catalogo.asistenteEnBaja(i.telefono(), evento.id()), evento.publicado() && !abiertos.isEmpty(),
                campana == null ? null : campana.codigo(),
                campana == null ? null : TextoDeInteres.precio(campana.precio(), campana.moneda()),
                catalogo.cuentaDelEvento(evento.id()).orElse(null), diaQueSeDice(i, evento, abiertos));
    }

    /** El día que eligió o, si solo dejó sus datos, el próximo con el registro abierto. */
    private LocalDateTime diaQueSeDice(Interesado i, EventoInfo evento, List<DiaInfo> abiertos) {
        if (i.etapa() == Etapa.DIA && i.dia() != null) {
            return catalogo.dias(evento.id()).stream().filter(d -> d.fecha().equals(i.dia())).findFirst()
                    .map(DiaInfo::inicioLocal).orElse(null);
        }
        return abiertos.isEmpty() ? null : abiertos.getFirst().inicioLocal();
    }

    private void cerrar(Cierre cierre, List<Interesado> filas, Instant ahora) {
        repositorio.cambiar(List.of(cierre.interesadoId()), EstadoInteresado.ESPERANDO, cierre.estado(), cierre.motivo(), ahora);
        filas.stream().filter(i -> i.id().equals(cierre.interesadoId())).findFirst().ifPresent(i ->
                auditoria.registrarConClave("sistema", Acciones.INTERESADO_CERRADO, "INTERESADO", i.id(),
                        Telefonos.huella(i.telefono()), cierre.motivo(), "{\"estado\":\"" + cierre.estado() + "\"}"));
    }

    /** Si el mensaje junta varios eventos, cita el consentimiento más reciente de la persona. */
    private static InteresAlBot.ConsentimientoAceptado consentimientoMasReciente(Oferta oferta) {
        Consentimiento c = oferta.eventos().stream().map(h -> h.interesado().consentimiento())
                .max(Comparator.comparing(Consentimiento::en)).orElseThrow();
        return new InteresAlBot.ConsentimientoAceptado(c.version(), c.texto(), c.en().atOffset(ZoneOffset.UTC).toString(),
                "LANDING");
    }

    private void pedirMensaje(String telefono, Oferta oferta, Instant ahora) {
        UUID id = Uuid7.nuevo();
        String nombre = oferta.eventos().stream().map(Hechos::interesado)
                .max(Comparator.comparing(Interesado::ultimaActividad)).orElseThrow().nombre();
        List<EventoOfrecido> eventos = new ArrayList<>();
        oferta.eventos().forEach(h -> eventos.add(new EventoOfrecido(h.interesado().eventoId(), h.campanaCodigo(),
                h.eventoNombre(), h.inicioDelDia() == null ? null : TextoDeInteres.dia(h.inicioDelDia()), h.precio(),
                h.interesado().etapa().name())));
        var solicitud = ArmadoDeSolicitud.armar(id, oferta.cuentaId(), telefono, nombre, eventos, consentimientoMasReciente(oferta));
        repositorio.insertarMensaje(new InteresMensaje(id, telefono, nombre, oferta.cuentaId(),
                eventos.stream().map(EventoOfrecido::eventoId).toList(), solicitud, EstadoMensaje.PENDIENTE, 0, ahora,
                ahora), ahora);
        repositorio.asignarMensaje(oferta.eventos().stream().map(h -> h.interesado().id()).toList(), id, ahora);
        auditoria.registrarConClave("sistema", Acciones.INTERESADO_MENSAJE_PEDIDO, "INTERES_MENSAJE", id,
                Telefonos.huella(telefono), solicitud.plantilla().nombre(),
                "{\"cuenta_id\":\"%s\",\"eventos\":%d}".formatted(oferta.cuentaId(), eventos.size()));
    }
}
