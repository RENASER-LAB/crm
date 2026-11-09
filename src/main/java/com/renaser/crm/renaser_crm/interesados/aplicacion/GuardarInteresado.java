package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.Consentimiento;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos;
import com.renaser.crm.renaser_crm.interesados.infra.CatalogoDeEventos.EventoInfo;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados;
import com.renaser.crm.renaser_crm.shared.ConsentimientoLanding;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code PUT /api/interesados}: guarda (o actualiza) lo que la persona lleva en la landing. Sin la casilla del
 * consentimiento vigente o con un celular inválido no se guarda nada (AC-02). Volver a llenar la landing solo actualiza
 * el nombre y la etapa, que nunca baja (regla 1); un evento que ya se ofreció, descartó o inscribió no vuelve a esperar
 * (regla 9).
 */
@Service
public class GuardarInteresado {

    private static final String ACTOR = "landing";
    private static final int CLAVE_MAX = 64;

    /** Lo que llega de la landing, ya sin formato HTTP. */
    public record Peticion(String eventoSlug, String nombre, String telefono, Etapa etapa, LocalDate dia,
                           boolean aceptado, String textoVersion, String textoAceptado, String ip,
                           Interesado.Origen origen, String campana, String clave) {
    }

    private final RepositorioInteresados repositorio;
    private final CatalogoDeEventos catalogo;
    private final TelefonoNormalizador normalizador;
    private final LimiteDePeticiones limites;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GuardarInteresado(RepositorioInteresados repositorio, CatalogoDeEventos catalogo,
                             TelefonoNormalizador normalizador, LimiteDePeticiones limites, AuditoriaService auditoria,
                             Clock reloj) {
        this.repositorio = repositorio;
        this.catalogo = catalogo;
        this.normalizador = normalizador;
        this.limites = limites;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** @return la clave de la visita, para retirar lo suyo después */
    @Transactional
    public String guardar(Peticion p) {
        exigirConsentimiento(p);
        String telefono = telefonoValido(p.telefono());
        if (!limites.permiteCelular(telefono)) {
            throw new RechazoConCodigoException(429, "demasiadas_peticiones", "Demasiadas peticiones para este celular.");
        }
        if (p.etapa() == Etapa.DIA && p.dia() == null) {
            throw new RechazoConCodigoException(422, "dia_requerido", "La etapa DIA necesita el día elegido.");
        }
        Instant ahora = reloj.instant();
        EventoInfo evento = eventoDe(p, ahora);
        String clave = claveDe(p.clave());
        retirarLoQueYaNoVale(p, telefono, evento.id(), clave, ahora);

        Optional<Interesado> existente = repositorio.porTelefonoYEvento(telefono, evento.id());
        Interesado guardado = existente.map(i -> actualizado(i, p, telefono, clave, ahora))
                .orElseGet(() -> nuevo(p, telefono, evento.id(), clave, ahora));
        if (existente.isPresent()) {
            repositorio.actualizar(guardado, ahora);
        } else {
            repositorio.insertar(guardado, ahora);
        }
        auditoria.registrarConClave(ACTOR, Acciones.INTERESADO_GUARDADO, "INTERESADO", guardado.id(),
                Telefonos.huella(telefono), guardado.estado().name(),
                "{\"evento_id\":\"%s\",\"etapa\":\"%s\",\"consentimiento\":\"%s\"}".formatted(evento.id(),
                        guardado.etapa(), guardado.consentimiento().version()));
        return clave;
    }

    private static void exigirConsentimiento(Peticion p) {
        if (!p.aceptado() || !ConsentimientoLanding.VERSION.equals(p.textoVersion())
                || p.textoAceptado() == null || p.textoAceptado().isBlank()) {
            throw new RechazoConCodigoException(422, "consentimiento_requerido",
                    "Hace falta la casilla de autorización vigente (" + ConsentimientoLanding.VERSION + ").");
        }
    }

    private String telefonoValido(String crudo) {
        try {
            return normalizador.normalizar(crudo);
        } catch (TelefonoInvalidoException e) {
            throw new RechazoConCodigoException(422, "telefono_invalido", "El celular no es válido.");
        }
    }

    /** Sin día elegido, si el evento ya no tiene días abiertos se usa el de la campaña de la landing (spec 026). */
    private EventoInfo eventoDe(Peticion p, Instant ahora) {
        EventoInfo evento = catalogo.porSlug(p.eventoSlug()).orElseThrow(() ->
                new RechazoConCodigoException(422, "evento_no_encontrado", "No existe ese evento."));
        if (p.etapa() == Etapa.DATOS && catalogo.diasAbiertos(evento, ahora).isEmpty()) {
            return catalogo.eventoDeLaCampana(p.campana()).flatMap(catalogo::porId)
                    .filter(otro -> !catalogo.diasAbiertos(otro, ahora).isEmpty()).orElse(evento);
        }
        return evento;
    }

    /** La clave que mandó la landing si es de una visita que ya conocemos; si no, una nueva e imposible de adivinar. */
    private String claveDe(String enviada) {
        boolean conocida = enviada != null && enviada.length() <= CLAVE_MAX && !repositorio.porClave(enviada).isEmpty();
        return conocida ? enviada : UUID.randomUUID().toString();
    }

    /**
     * Gana el último celular: lo del anterior que nunca se ofreció queda retirado. Y quien eligió un día deja de
     * querer el evento genérico con el que empezó.
     */
    private void retirarLoQueYaNoVale(Peticion p, String telefono, UUID eventoId, String clave, Instant ahora) {
        List<Interesado> visita = repositorio.porClave(clave);
        repositorio.cambiar(visita.stream().filter(i -> !i.telefono().equals(telefono)).map(Interesado::id).toList(),
                EstadoInteresado.ESPERANDO, EstadoInteresado.RETIRADO, "celular_cambiado", ahora);
        if (p.etapa() == Etapa.DIA) {
            repositorio.cambiar(visita.stream().filter(i -> i.telefono().equals(telefono) && i.etapa() == Etapa.DATOS
                    && !i.eventoId().equals(eventoId)).map(Interesado::id).toList(),
                    EstadoInteresado.ESPERANDO, EstadoInteresado.RETIRADO, "eligio_dia", ahora);
        }
    }

    private Interesado nuevo(Peticion p, String telefono, UUID eventoId, String clave, Instant ahora) {
        return new Interesado(Uuid7.nuevo(), telefono, eventoId, p.nombre().strip(), p.etapa(), diaSiHay(p), clave,
                p.campana(), consentimiento(p, ahora), p.origen(), estadoInicial(telefono, eventoId, null), null,
                ahora, null, ahora);
    }

    private Interesado actualizado(Interesado i, Peticion p, String telefono, String clave, Instant ahora) {
        Etapa etapa = i.etapa().max(p.etapa());
        LocalDate dia = p.etapa() == Etapa.DIA ? p.dia() : i.dia();
        EstadoInteresado estado = estadoInicial(telefono, i.eventoId(), i.estado());
        boolean reabre = estado == EstadoInteresado.ESPERANDO && i.estado() != EstadoInteresado.ESPERANDO;
        return new Interesado(i.id(), telefono, i.eventoId(), p.nombre().strip(), etapa, dia, clave,
                p.campana() != null ? p.campana() : i.campanaCodigo(), consentimiento(p, ahora), p.origen(), estado,
                reabre || estado != i.estado() ? null : i.motivo(), ahora, reabre ? null : i.interesMensajeId(),
                i.creadoEn());
    }

    /** Quien está en la lista de baja o ya se inscribió no espera; a quien se retiró o venció sin ofrecerse, vuelve a esperar. */
    private EstadoInteresado estadoInicial(String telefono, UUID eventoId, EstadoInteresado anterior) {
        if (catalogo.telefonoSuprimido(telefono)) {
            return EstadoInteresado.SUPRIMIDO;
        }
        if (catalogo.esAsistente(telefono, eventoId)) {
            return EstadoInteresado.INSCRITO;
        }
        if (anterior == null || anterior.reabreAlVolver()) {
            return EstadoInteresado.ESPERANDO;
        }
        return anterior;
    }

    private static Consentimiento consentimiento(Peticion p, Instant ahora) {
        return new Consentimiento(p.textoVersion(), p.textoAceptado(), ahora, p.ip());
    }

    private static LocalDate diaSiHay(Peticion p) {
        return p.etapa() == Etapa.DIA ? p.dia() : null;
    }
}
