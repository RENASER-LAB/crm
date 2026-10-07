package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Volver a revisar una versión ya escrita contra los días de ahora (specs/003, T032 y T033). Se
 * usa al cambiar los días anunciados y al descargar, porque los días también cambian sin tocar el
 * flyer: pasa un día, o se editan los de la campaña.
 *
 * <ul>
 *   <li>Lo que aparece se guarda como hallazgo abierto, bloqueante y determinista.</li>
 *   <li>Los hallazgos deterministas abiertos que dejan de aplicar se cierran solos, firmados por
 *   {@value #SISTEMA}.</li>
 *   <li>Lo que descartó una persona se respeta; lo que cerró el sistema puede volver a abrirse.</li>
 *   <li>Si la revisión deja libre a la v1 (cerró su último hallazgo) y no hay ninguna en uso, entra
 *   en uso sola (FR-013), salvo que esté marcada «no sirve» (entrevista de T037).</li>
 * </ul>
 *
 * <p>No abre transacción: va dentro de la de quien la llama.
 */
@Component
public class RevisionDeNuevo {

    /** Quien firma los hallazgos que se cierran solos. */
    public static final String SISTEMA = "sistema";

    static final String YA_NO_APLICA = "Ya no aplica: cambiaron los días anunciados";

    /** Cuántos hallazgos se abrieron y cuántos se cerraron. */
    public record Cambios(int nuevos, int cerrados) {

        static final Cambios NINGUNO = new Cambios(0, 0);

        Cambios mas(Cambios otros) {
            return new Cambios(nuevos + otros.nuevos, cerrados + otros.cerrados);
        }

        /** Para el detalle de la auditoría; vacío si no cambió nada. */
        String resumen() {
            return nuevos == 0 && cerrados == 0 ? "" : " · revisión: " + nuevos + " hallazgos nuevos, " + cerrados + " cerrados";
        }
    }

    private static final Logger log = LoggerFactory.getLogger(RevisionDeNuevo.class);

    private final RevisionFlyer revision;
    private final HallazgoFlyerRepository hallazgos;
    private final FlyerRepository flyers;
    private final ObjectMapper json;
    private final Clock reloj;

    public RevisionDeNuevo(RevisionFlyer revision, HallazgoFlyerRepository hallazgos, FlyerRepository flyers,
                           ObjectMapper json, Clock reloj) {
        this.revision = revision;
        this.hallazgos = hallazgos;
        this.flyers = flyers;
        this.json = json;
        this.reloj = reloj;
    }

    /**
     * @param flyer el de la campaña, ya guardado
     * @param d     los datos de ahora: los días anunciados y su zona
     */
    public Cambios revisar(VersionFlyer v, Flyer flyer, Datos d, Instant ahora) {
        ContenidoFlyer contenido;
        try {
            contenido = json.readValue(v.getContenido(), ContenidoFlyer.class);
        } catch (RuntimeException e) {
            log.warn("v{} de la campaña {} no se pudo volver a revisar: {}", v.getNumero(), v.getCampanaId(), e.toString());
            return Cambios.NINGUNO;
        }
        List<RevisionFlyer.Encontrado> vigentes = revision.revisar(contenido, d.dias(), d.zona());
        Set<String> claves = vigentes.stream().map(RevisionDeNuevo::clave).collect(Collectors.toSet());
        List<HallazgoFlyer> previos = hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v.getId());

        // Ya está: abierto, o descartado por una persona. Lo que cerró el sistema puede volver.
        Set<String> yaEstan = new HashSet<>();
        for (HallazgoFlyer h : previos) {
            if (h.getEstado() == HallazgoFlyer.Estado.ABIERTO || !SISTEMA.equals(h.getDescartadoPor())) {
                yaEstan.add(clave(h));
            }
        }
        int nuevos = 0;
        for (RevisionFlyer.Encontrado e : vigentes) {
            if (yaEstan.add(clave(e))) {
                hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v.getId(),
                        e.tipo(), Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA, e.campo(), e.fragmento(),
                        e.esperado()));
                nuevos++;
            }
        }
        int cerrados = 0;
        for (HallazgoFlyer h : previos) {
            if (h.getEstado() == HallazgoFlyer.Estado.ABIERTO && h.getOrigen() == Hallazgo.Origen.DETERMINISTA
                    && !claves.contains(clave(h))) {
                h.descartar(YA_NO_APLICA, SISTEMA, ahora);
                hallazgos.save(h);
                cerrados++;
            }
        }

        if (cerrados > 0 && v.getNumero() == 1 && flyer.getVersionEnUsoId() == null
                && v.getVeredicto() != VersionFlyer.Veredicto.NO_SIRVE && !hallazgos.bloqueada(v.getId())) {
            flyer.ponerEnUso(v.getId(), ahora);
            flyers.save(flyer);
        }
        return new Cambios(nuevos, cerrados);
    }

    private static String clave(RevisionFlyer.Encontrado e) {
        return e.tipo() + "|" + e.campo() + "|" + e.fragmento();
    }

    private static String clave(HallazgoFlyer h) {
        return h.getTipo() + "|" + h.getCampo() + "|" + h.getFragmento();
    }
}
