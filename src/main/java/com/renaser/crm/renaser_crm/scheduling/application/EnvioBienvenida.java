package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Envía un paso de la bienvenida (specs/019) cuando su fila de agenda despierta.
 *
 * <ol>
 *   <li>Lee la bienvenida <b>ahora</b>, no al programar: si el equipo la cambió, sale la de hoy; si quitó ese paso,
 *       queda {@code SUPRIMIDO} con su motivo.</li>
 *   <li>Intenta el mensaje libre (texto, o el archivo por enlace firmado con su pie). Con la ventana de 24 h abierta,
 *       sale.</li>
 *   <li>Si el gate o el canal dicen que la ventana está cerrada: la plantilla de respaldo del paso (con el archivo en
 *       el encabezado) o, sin plantilla, {@code SUPRIMIDO} con {@value #VENTANA_CERRADA_SIN_PLANTILLA}.</li>
 *   <li>Si el canal falla, la fila se reintenta un número acotado de veces y después queda {@code FALLIDO}. Cada paso
 *       es su propia fila: uno que falla no frena a los demás.</li>
 * </ol>
 *
 * <p>El enlace vence a {@link #VIGENCIA_ENLACE} del instante lógico de la fila, no de ahora: el mismo envío arma
 * siempre la misma solicitud y un reintento no choca con la idempotencia del servicio de conversación.
 */
@Component
public class EnvioBienvenida {

    private static final Logger log = LoggerFactory.getLogger(EnvioBienvenida.class);

    static final String VENTANA_CERRADA_SIN_PLANTILLA = "VENTANA_CERRADA_SIN_PLANTILLA";
    static final String SIN_PASO = "BIENVENIDA_SIN_PASO: la bienvenida cambió o se borró después de programarse";
    static final String VIA_LIBRE = "bienvenida: mensaje libre (ventana de 24 h abierta)";
    static final String VIA_RESPALDO = "bienvenida: plantilla de respaldo (ventana de 24 h cerrada)";
    static final Duration VIGENCIA_ENLACE = Duration.ofDays(7);

    private final ObjectProvider<BienvenidaDe> bienvenidas;
    private final ObjectProvider<EnlacesDeArchivos> enlaces;
    private final MensajeriaSaliente mensajeria;
    private final SchedulingProperties propiedades;

    public EnvioBienvenida(ObjectProvider<BienvenidaDe> bienvenidas, ObjectProvider<EnlacesDeArchivos> enlaces,
                           MensajeriaSaliente mensajeria, SchedulingProperties propiedades) {
        this.bienvenidas = bienvenidas;
        this.enlaces = enlaces;
        this.mensajeria = mensajeria;
        this.propiedades = propiedades;
    }

    public EnvioEjecutor.Resultado enviar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config) {
        OptionalInt posicion = AgendaBienvenida.posicion(fila.getPlantilla());
        BienvenidaDe fuente = bienvenidas.getIfAvailable();
        if (posicion.isEmpty() || fuente == null) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO, SIN_PASO, null);
        }
        Optional<BienvenidaDe.Paso> paso;
        try {
            paso = fuente.para(contexto.asistenteId(), contexto.evento().id())
                    .flatMap(plan -> plan.pasos().stream().filter(p -> p.posicion() == posicion.getAsInt()).findFirst());
        } catch (RuntimeException e) {
            return reintentar(fila, "bienvenida ilegible: " + e.getMessage());
        }
        if (paso.isEmpty()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO, SIN_PASO, null);
        }

        MedioPorEnlace medio;
        try {
            medio = medio(fila, paso.get());
        } catch (RuntimeException e) {
            return reintentar(fila, "sin enlace para el archivo: " + e.getMessage());
        }
        PeticionEnvio libre = (medio == null
                ? PeticionEnvio.texto(contexto.asistenteId(), contexto.telefonoE164(), paso.get().texto(), OrigenEnvio.AGENDA)
                : PeticionEnvio.medio(contexto.asistenteId(), contexto.telefonoE164(), medio, paso.get().texto(),
                        OrigenEnvio.AGENDA))
                .conClave(EnvioEjecutor.clave(fila, ""), fila.getMomentoLogico()).conCuenta(contexto.cuentaWhatsapp());
        ResultadoEnvio resultado = mensajeria.enviar(libre);
        log.info("bienvenida.libre asistenteId={} paso={} tipo={} estado={} motivo={}", contexto.asistenteId(),
                posicion.getAsInt(), paso.get().tipo(), resultado.estado(), resultado.motivo());
        if (resultado.salio()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.ENVIADO, VIA_LIBRE, resultado.outboxId(),
                    resultado.providerMessageId());
        }
        Optional<EnvioEjecutor.Resultado> deCalendario = EnvioEjecutor.porCalendario(fila, resultado);
        if (deCalendario.isPresent()) {
            return deCalendario.get();
        }
        if (cerroLaVentana(resultado)) {
            return conRespaldo(fila, contexto, config, paso.get(), medio, resultado);
        }
        if (resultado.estado() == ResultadoEnvio.Estado.FALLIDO) {
            return reintentar(fila, resultado.motivo());
        }
        return new EnvioEjecutor.Resultado(EnvioEjecutor.aEstadoEnvio(resultado.estado()), resultado.motivo(),
                resultado.outboxId(), resultado.providerMessageId());
    }

    private EnvioEjecutor.Resultado conRespaldo(EnvioProgramadoEntity fila, MessagingContext contexto,
                                                EventConfig config, BienvenidaDe.Paso paso, MedioPorEnlace medio,
                                                ResultadoEnvio libre) {
        if (paso.plantillaRespaldo() == null) {
            log.info("bienvenida.sin_respaldo asistenteId={} paso={}", contexto.asistenteId(), paso.posicion());
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO,
                    VENTANA_CERRADA_SIN_PLANTILLA + " (" + libre.motivo() + ")", libre.outboxId());
        }
        var params = ParametrosPlantilla.nombreYEvento(contexto, config);
        PeticionEnvio plantilla = (medio == null
                ? PeticionEnvio.plantilla(contexto.asistenteId(), contexto.telefonoE164(), paso.plantillaRespaldo(),
                        params, OrigenEnvio.AGENDA)
                : PeticionEnvio.plantillaConMedio(contexto.asistenteId(), contexto.telefonoE164(),
                        paso.plantillaRespaldo(), params, medio, OrigenEnvio.AGENDA))
                .conClave(EnvioEjecutor.clave(fila, ":respaldo"), fila.getMomentoLogico()).conCuenta(contexto.cuentaWhatsapp());
        ResultadoEnvio resultado = mensajeria.enviar(plantilla);
        log.info("bienvenida.respaldo asistenteId={} paso={} plantilla={} estado={} motivo={}", contexto.asistenteId(),
                paso.posicion(), paso.plantillaRespaldo(), resultado.estado(), resultado.motivo());
        if (resultado.salio()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.ENVIADO, VIA_RESPALDO, resultado.outboxId(),
                    resultado.providerMessageId());
        }
        Optional<EnvioEjecutor.Resultado> deCalendario = EnvioEjecutor.porCalendario(fila, resultado);
        if (deCalendario.isPresent()) {
            return deCalendario.get();
        }
        if (resultado.estado() == ResultadoEnvio.Estado.FALLIDO) {
            return reintentar(fila, resultado.motivo());
        }
        return new EnvioEjecutor.Resultado(EnvioEjecutor.aEstadoEnvio(resultado.estado()), resultado.motivo(),
                resultado.outboxId(), resultado.providerMessageId());
    }

    /** El archivo del paso por enlace firmado; {@code null} en un texto. */
    private MedioPorEnlace medio(EnvioProgramadoEntity fila, BienvenidaDe.Paso paso) {
        if (paso.archivoClave() == null) {
            return null;
        }
        EnlacesDeArchivos fuente = enlaces.getIfAvailable();
        if (fuente == null) {
            throw new IllegalStateException("no hay quien firme enlaces de archivos");
        }
        String enlace = fuente.enlace(paso.archivoClave(), paso.archivoMime(),
                fila.getMomentoLogico().plus(VIGENCIA_ENLACE));
        return new MedioPorEnlace(MedioPorEnlace.Tipo.valueOf(paso.tipo()), enlace, paso.archivoMime(),
                paso.archivoNombre());
    }

    /**
     * La ventana de 24 h cerrada, dicha por el gate del CRM ({@code VENTANA_CERRADA}), por el servicio de conversación
     * ({@code ventana_cerrada}) o por Meta (131047, {@code ventana_24h_cerrada}).
     */
    static boolean cerroLaVentana(ResultadoEnvio resultado) {
        if (resultado.motivo() == null || resultado.estado() == ResultadoEnvio.Estado.ENVIADO) {
            return false;
        }
        String motivo = resultado.motivo().toLowerCase(Locale.ROOT);
        return motivo.contains("ventana_cerrada") || motivo.contains("ventana_24h_cerrada")
                || motivo.contains("131047");
    }

    /** Falla del canal o dato que falta: se reintenta acotado, como cualquier fila de la agenda; después, FALLIDO. */
    private EnvioEjecutor.Resultado reintentar(EnvioProgramadoEntity fila, String motivo) {
        if (fila.getIntentos() + 1 < propiedades.maxIntentosDatos()) {
            log.warn("bienvenida.reintento id={} intento={}/{} motivo={}", fila.getId(), fila.getIntentos() + 1,
                    propiedades.maxIntentosDatos(), motivo);
            return new EnvioEjecutor.Resultado(EstadoEnvio.DIFERIDO, motivo, null);
        }
        log.error("bienvenida.abandonada id={} intentos={} motivo={}", fila.getId(), fila.getIntentos() + 1, motivo);
        return new EnvioEjecutor.Resultado(EstadoEnvio.FALLIDO, motivo, null);
    }
}
