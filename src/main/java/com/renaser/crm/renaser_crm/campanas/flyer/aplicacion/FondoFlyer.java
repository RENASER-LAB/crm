package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * El fondo sintético del flyer (specs/003, FR-020 a FR-023, T043): pedirlo, quitarlo y servirlo a la consola.
 *
 * <ul>
 *   <li>Escena de 10 a 500 caracteres. La consola la rellena con el nombre del evento y la dirección de
 *   foto (specs/005, FR-130).</li>
 *   <li>Se puede pedir aunque haya foto, y el fondo nuevo pasa a ser la imagen del flyer; la foto se
 *   conserva y se puede volver a elegir (specs/005, FR-130). Una petición repetida no cambia la
 *   elección. Quitar el fondo elegido vuelve a la regla de antes: la foto si la hay.</li>
 *   <li>503 si el fondo está apagado, sin clave o el servicio falla (FR-022). El resto del flyer sigue igual.</li>
 *   <li>Cada llamada que llegó al servicio queda en {@code uso_ia} como {@code FONDO_FLYER}, también
 *   si falla, con costo desconocido si no se informó (FR-031, como el texto).</li>
 *   <li>Idempotente por {@code idPeticion}: la clave del fondo lo lleva
 *   ({@code campanas/<campaña>/flyer/fondo-<idPeticion>.<ext>}), así que repetir la misma petición
 *   devuelve el mismo fondo sin otra llamada ni otro costo (FR-033). Mientras se genera un fondo
 *   para una campaña, otra petición da 409: un doble clic no paga dos imágenes.</li>
 *   <li>Se guarda junto a la foto, donde el rol de la EC2 ya puede escribir (entrevista de T030).
 *   Quitarlo no lo borra del almacén.</li>
 * </ul>
 */
@Service
public class FondoFlyer {

    public static final int ESCENA_MIN = 10;

    /** El fondo y si se acaba de crear ({@code false}: era una petición repetida). */
    public record Pedido(Flyer flyer, boolean nuevo) {
    }

    /** Los bytes y su tipo, para servirlo a la consola; la etiqueta solo cambia si cambia el fondo. */
    public record Fondo(byte[] contenido, String tipo, String etiqueta) {
    }

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final AlmacenLandings almacen;
    private final GeneradorFondos generador;
    private final CostoIa costo;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final TransactionTemplate transaccion;
    /** Las campañas con un fondo en camino. El CRM corre en una sola instancia. */
    private final Map<UUID, UUID> enCurso = new ConcurrentHashMap<>();

    public FondoFlyer(CampanaRepository campanas, FlyerRepository flyers, AlmacenLandings almacen,
                      GeneradorFondos generador, CostoIa costo, AuditoriaService auditoria, Clock reloj,
                      PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.almacen = almacen;
        this.generador = generador;
        this.costo = costo;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @throws DatoNoProcesableException     422 sin idPeticion o con una escena fuera de 10 a 500 caracteres
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada o ya se está generando otro fondo
     * @throws FondoNoDisponibleException    503 si está apagado o el servicio no dio una imagen
     */
    public Pedido pedir(UUID campanaId, UUID idPeticion, String escena) {
        if (idPeticion == null) {
            throw new DatoNoProcesableException("Falta el idPeticion");
        }
        String limpia = escena == null ? "" : escena.strip();
        if (limpia.length() < ESCENA_MIN || limpia.length() > Flyer.ESCENA_MAX) {
            throw new DatoNoProcesableException("La descripción del fondo tiene que tener entre " + ESCENA_MIN + " y "
                    + Flyer.ESCENA_MAX + " caracteres");
        }
        editable(campanaId);
        String prefijo = "campanas/" + campanaId + "/flyer/fondo-" + idPeticion + ".";
        Optional<Flyer> actual = flyers.findById(campanaId);
        if (actual.isPresent() && actual.get().getFondoClave() != null && actual.get().getFondoClave().startsWith(prefijo)) {
            return new Pedido(actual.get(), false);
        }
        if (!generador.disponible()) {
            throw new FondoNoDisponibleException("está apagado o le falta la clave del servicio de imágenes");
        }
        if (enCurso.putIfAbsent(campanaId, idPeticion) != null) {
            throw new OperacionNoPermitidaException("Ya se está generando un fondo para esta campaña; espera a que termine");
        }
        try {
            GeneradorFondos.Resultado r = generador.generar(limpia);
            String tipo = r.disponible() && r.imagen() != null ? FotoFlyer.tipoPorFirma(r.imagen()).orElse(null) : null;
            if (tipo == null) {
                if (r.llegoAlServicio()) {
                    costo.registrarFondo(campanaId, r.uso());
                }
                throw new FondoNoDisponibleException(r.disponible() ? "el servicio devolvió algo que no es una imagen"
                        : r.motivo() == null ? "sin imagen" : r.motivo());
            }
            String clave = prefijo + (switch (tipo) {
                case "image/png" -> "png";
                case "image/jpeg" -> "jpg";
                default -> "webp";
            });
            almacen.guardar(clave, r.imagen(), tipo);
            return transaccion.execute(estado -> {
                Instant ahora = reloj.instant();
                Flyer flyer = flyers.findById(campanaId).orElseGet(() -> new Flyer(campanaId, ahora));
                flyer.ponerFondo(clave, limpia, ahora);
                flyers.save(flyer);
                costo.registrarFondo(campanaId, r.uso());
                auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_FONDO, "FLYER", campanaId, null,
                        limpia.length() > 120 ? limpia.substring(0, 119) + "…" : limpia);
                return new Pedido(flyer, true);
            });
        } finally {
            enCurso.remove(campanaId, idPeticion);
        }
    }

    /** Quitar el fondo. Sin fondo, no hace nada. No lo borra del almacén. */
    @Transactional
    public void quitar(UUID campanaId) {
        editable(campanaId);
        Flyer flyer = flyers.findById(campanaId).filter(Flyer::tieneFondo).orElse(null);
        if (flyer == null) {
            return;
        }
        flyer.quitarFondo(reloj.instant());
        flyers.save(flyer);
        auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_FONDO_QUITADO, "FLYER", campanaId, null, null);
    }

    /**
     * Los bytes del fondo, solo para la consola (FR-023). Se puede ver aunque la campaña esté archivada.
     *
     * @throws RecursoNoEncontradoException 404 si la campaña no existe o no tiene fondo
     */
    public Fondo leer(UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        Flyer flyer = flyers.findById(campanaId).filter(Flyer::tieneFondo)
                .orElseThrow(() -> new RecursoNoEncontradoException("El flyer no tiene fondo"));
        String clave = flyer.getFondoClave();
        byte[] bytes = almacen.leer(clave);
        String tipo = FotoFlyer.tipoPorFirma(bytes).orElse("image/png");
        return new Fondo(bytes, tipo, clave.substring(clave.lastIndexOf('/') + 1));
    }

    private void editable(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
    }
}
