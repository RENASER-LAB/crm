package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.campanas.montaje.ReemplazoEnHtml;
import com.renaser.crm.renaser_crm.campanas.revision.PropuestasDeArreglo;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * «Arreglar» en la revisión: cambia en el HTML de la versión vigente el texto de cada hallazgo por
 * el que se eligió y sube el resultado como versión nueva, por el mismo camino que una subida a
 * mano. La nueva se revisa sola; la anterior queda intacta, así que un arreglo equivocado se
 * deshace subiendo otra vez el archivo de diseño.
 *
 * <p>Solo hallazgos abiertos de la revisión vigente y de un tipo que se arregla con texto
 * ({@link PropuestasDeArreglo#arreglable}). Un fragmento que no está tal cual en el HTML (partido
 * por etiquetas, por ejemplo) se informa como no encontrado y no bloquea los demás.
 */
@Service
public class ArreglosDeHtml {

    static final int MAX_TEXTO = 200;

    private final Situaciones situaciones;
    private final AlmacenLandings almacen;
    private final GestionVariantes variantes;
    private final AuditoriaService auditoria;

    public ArreglosDeHtml(Situaciones situaciones, AlmacenLandings almacen, GestionVariantes variantes,
                          AuditoriaService auditoria) {
        this.situaciones = situaciones;
        this.almacen = almacen;
        this.variantes = variantes;
        this.auditoria = auditoria;
    }

    /** Qué texto va en lugar del fragmento de un hallazgo. */
    public record Cambio(UUID hallazgoId, String por) {
    }

    /**
     * @param version    la versión que quedó vigente (la nueva, o la misma si no cambió nada)
     * @param sinCambios ningún fragmento se encontró en el HTML: no se creó versión
     */
    public record Resultado(int version, boolean sinCambios, List<UUID> aplicados, List<UUID> noEncontrados) {
    }

    public Resultado arreglar(UUID varianteId, List<Cambio> cambios) {
        if (cambios == null || cambios.isEmpty()) {
            throw new DatoInvalidoException("No hay nada que arreglar");
        }
        Situaciones.Situacion s = situaciones.de(varianteId);
        Version vigente = s.vigente().orElseThrow(() ->
                new OperacionNoPermitidaException("La variante todavía no tiene HTML"));
        Map<UUID, Hallazgo> abiertos = s.hallazgos().stream()
                .filter(h -> h.getEstado() == Hallazgo.Estado.ABIERTO)
                .collect(Collectors.toMap(Hallazgo::getId, Function.identity()));

        String html = new String(almacen.leer(vigente.getClaveObjeto()), StandardCharsets.UTF_8);
        List<UUID> aplicados = new ArrayList<>();
        List<UUID> noEncontrados = new ArrayList<>();
        StringBuilder detalle = new StringBuilder("[");
        for (Cambio c : cambios) {
            Hallazgo h = abiertos.get(c.hallazgoId());
            if (h == null) {
                throw new OperacionNoPermitidaException("El hallazgo " + c.hallazgoId()
                        + " no está abierto en la revisión vigente: vuelve a cargar la página");
            }
            if (!PropuestasDeArreglo.arreglable(h.getTipo())) {
                throw new OperacionNoPermitidaException("«" + h.getTipo() + "» no se arregla cambiando un texto: "
                        + "hay que corregir el HTML de diseño");
            }
            String por = c.por() == null ? "" : c.por().strip();
            if (por.isEmpty() || por.length() > MAX_TEXTO) {
                throw new DatoInvalidoException("El texto nuevo tiene que tener entre 1 y " + MAX_TEXTO + " caracteres");
            }
            ReemplazoEnHtml.Resultado r = ReemplazoEnHtml.reemplazar(html, h.getFragmento(), por);
            if (r.reemplazos() == 0) {
                noEncontrados.add(h.getId());
                continue;
            }
            html = r.html();
            aplicados.add(h.getId());
            if (detalle.length() > 1) {
                detalle.append(',');
            }
            detalle.append("{\"de\":").append(json(h.getFragmento())).append(",\"por\":").append(json(por))
                    .append(",\"veces\":").append(r.reemplazos()).append('}');
        }
        if (aplicados.isEmpty()) {
            return new Resultado(vigente.getNumero(), true, aplicados, noEncontrados);
        }

        GestionVariantes.Subida subida = variantes.subirVersion(varianteId,
                "arreglo-v" + vigente.getNumero() + ".html", html.getBytes(StandardCharsets.UTF_8));
        auditoria.registrar(GestionCampanas.ACTOR, Acciones.VARIANTE_ARREGLADA, "VARIANTE", varianteId,
                "v" + vigente.getNumero() + " → v" + subida.numero(), detalle.append(']').toString());
        return new Resultado(subida.numero(), subida.sinCambios(), aplicados, noEncontrados);
    }

    private static String json(String texto) {
        return '"' + texto.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
