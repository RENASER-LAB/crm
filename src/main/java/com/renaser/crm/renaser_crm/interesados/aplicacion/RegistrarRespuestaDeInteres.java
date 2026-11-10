package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.RespuestasDeInteres.Respuesta;
import com.renaser.crm.renaser_crm.interesados.RespuestasDeInteres.Resultado;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.InteresMensaje;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.infra.RepositorioInteresados;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import com.renaser.crm.renaser_crm.shared.events.RespuestaDeInteresRegistrada;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La persona contestó al mensaje de interés y el bot lo informa ({@code interes.respuesta}). «Ahora no» descarta todos los
 * eventos de ese mensaje; «Sí» los deja ofrecidos: la inscripción llega como siempre y los pasa a {@code INSCRITO}.
 *
 * <p>Puede llegar un «Sí» y después un «Ahora no», o al revés: gana la {@code entity_version} más alta, y un aviso de
 * versión igual o menor a la ya aplicada se ignora. Un «Sí» posterior a un «Ahora no» reabre lo que ese «Ahora no»
 * descartó (nunca lo descartado por otra razón).
 */
@Service
public class RegistrarRespuestaDeInteres {

    static final String MOTIVO_AHORA_NO = "ahora_no";

    private final RepositorioInteresados repositorio;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final ApplicationEventPublisher publicador;

    public RegistrarRespuestaDeInteres(RepositorioInteresados repositorio, AuditoriaService auditoria, Clock reloj,
                                       ApplicationEventPublisher publicador) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.publicador = publicador;
    }

    /**
     * @param telefonoDelSujeto quien contestó según el canal; si no es la persona del mensaje, se ignora
     * @param version           la {@code entity_version} del aviso
     * @param alcanza           los eventos que la credencial del bot puede tocar
     */
    @Transactional
    public Resultado registrar(UUID mensajeId, String telefonoDelSujeto, Respuesta respuesta, long version,
                               Predicate<UUID> alcanza) {
        Optional<InteresMensaje> mensaje = repositorio.mensaje(mensajeId).filter(m -> m.telefono().equals(telefonoDelSujeto));
        if (mensaje.isEmpty() || version <= repositorio.versionDeRespuesta(mensajeId)) {
            return Resultado.IGNORADO;
        }
        Instant ahora = reloj.instant();
        List<Interesado> afectados = respuesta == Respuesta.NO ? descartar(mensajeId, alcanza, ahora)
                : reabrir(mensajeId, alcanza, ahora);
        repositorio.anotarRespuesta(mensajeId, respuesta.name(), version, ahora);
        auditoria.registrarConClave("conversacion", Acciones.INTERESADO_RESPUESTA, "INTERES_MENSAJE", mensajeId,
                Telefonos.huella(telefonoDelSujeto), respuesta.name(), "{\"eventos\":" + afectados.size() + "}");
        // El Seguimiento (spec 031) recalcula el puntaje de esa persona al instante, cuando esta transacción termina.
        publicador.publishEvent(new RespuestaDeInteresRegistrada(telefonoDelSujeto));
        return Resultado.APLICADO;
    }

    private List<Interesado> descartar(UUID mensajeId, Predicate<UUID> alcanza, Instant ahora) {
        List<Interesado> ofrecidos = delMensaje(mensajeId, EstadoInteresado.OFRECIDO, alcanza);
        repositorio.cambiar(ids(ofrecidos), EstadoInteresado.OFRECIDO, EstadoInteresado.DESCARTADO, MOTIVO_AHORA_NO, ahora);
        return ofrecidos;
    }

    private List<Interesado> reabrir(UUID mensajeId, Predicate<UUID> alcanza, Instant ahora) {
        List<Interesado> descartados = delMensaje(mensajeId, EstadoInteresado.DESCARTADO, alcanza).stream()
                .filter(i -> MOTIVO_AHORA_NO.equals(i.motivo())).toList();
        repositorio.cambiar(ids(descartados), EstadoInteresado.DESCARTADO, EstadoInteresado.OFRECIDO, null, ahora);
        return descartados;
    }

    private List<Interesado> delMensaje(UUID mensajeId, EstadoInteresado estado, Predicate<UUID> alcanza) {
        return repositorio.delMensaje(mensajeId).stream()
                .filter(i -> i.estado() == estado && alcanza.test(i.eventoId())).toList();
    }

    private static List<UUID> ids(List<Interesado> filas) {
        return filas.stream().map(Interesado::id).toList();
    }
}
