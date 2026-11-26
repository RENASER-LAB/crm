package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.shared.DatosPersonales;
import com.renaser.crm.renaser_crm.shared.Sha256;
import com.renaser.crm.renaser_crm.shared.ports.DocumentosDelAgente;
import com.renaser.crm.renaser_crm.shared.ports.CifrasDeLaMarca;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca;
import com.renaser.crm.renaser_crm.shared.ports.InstruccionesDelAgente;
import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme.ExperimentoDelContexto;
import com.renaser.crm.renaser_crm.shared.ports.ResumenDelCoach;
import com.renaser.crm.renaser_crm.shared.ports.TableroDeLaMarca;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Junta lo que el modelo puede citar (spec 043, FR-18): las cifras de la marca de la 032, el tablero, los A/B, lo que cuenta el bot (sin datos
 * personales) y cómo les fue a los cambios aprobados antes. <b>Lo arma el CRM, nunca la IA</b>; el Validador exige que cada cambio cite una de estas cifras.
 */
@Service
class ArmarContextoDelCoach {

    private static final int EXPERIMENTOS_MAXIMOS = 5;

    private final CifrasDeLaMarca cifrasDeMarca;
    private final TableroDeLaMarca tablero;
    private final ExperimentosDeLaMarca experimentos;
    private final ResumenDelCoach resumenDelBot;
    private final InstruccionesDelAgente instrucciones;
    private final DocumentosDelAgente documentos;
    private final RepositorioDelCoach repositorio;
    private final ObjectMapper json;

    ArmarContextoDelCoach(CifrasDeLaMarca cifrasDeMarca, TableroDeLaMarca tablero, ExperimentosDeLaMarca experimentos, ResumenDelCoach resumenDelBot,
                          InstruccionesDelAgente instrucciones, DocumentosDelAgente documentos,
                          RepositorioDelCoach repositorio, ObjectMapper json) {
        this.documentos = documentos;
        this.cifrasDeMarca = cifrasDeMarca;
        this.tablero = tablero;
        this.experimentos = experimentos;
        this.resumenDelBot = resumenDelBot;
        this.instrucciones = instrucciones;
        this.repositorio = repositorio;
        this.json = json;
    }

    /** Vacío si la marca ya no existe. */
    Optional<ContextoDelCoach> armar(UUID marcaId, LocalDate desde, LocalDate hasta) {
        return cifrasDeMarca.de(marcaId, desde, hasta).map(base -> {
            Map<String, BigDecimal> cifras = new TreeMap<>(base.cifras());
            cifras.putAll(tablero.totales(marcaId, desde, hasta));
            var resumen = resumenDelBot.semana(marcaId, desde, hasta);
            resumen.ifPresent(r -> cifras.putAll(r.cifras()));
            List<ExperimentoDelContexto> lista = new ArrayList<>();
            int n = 0;
            for (var e : experimentos.deLaMarca(marcaId)) {
                if (++n > EXPERIMENTOS_MAXIMOS) break;
                lista.add(new ExperimentoDelContexto(e.id(), e.flujo(), e.paso(), e.varianteA(), e.varianteB(), e.veredicto()));
                cifras.put("experimento_" + n + "_enviosA", BigDecimal.valueOf(e.enviosA()));
                cifras.put("experimento_" + n + "_enviosB", BigDecimal.valueOf(e.enviosB()));
                cifras.put("experimento_" + n + "_avanzaronA", BigDecimal.valueOf(e.avanzaronA()));
                cifras.put("experimento_" + n + "_avanzaronB", BigDecimal.valueOf(e.avanzaronB()));
            }
            List<String> previos = repositorio.cambiosDecididos(marcaId, 8).stream()
                    .map(c -> c.tipo() + " | " + c.titulo() + " | " + c.estado()).toList();
            String texto = instrucciones.instrucciones(marcaId).filter(t -> !DatosPersonales.contieneOdocumento(t)).orElse(null);
            Integer version = instrucciones.versionVigente(marcaId).orElse(null);
            List<String> objeciones = limpias(resumen.map(ResumenDelCoach.Resumen::objeciones).orElse(List.of()));
            List<String> motivos = limpias(resumen.map(ResumenDelCoach.Resumen::motivosDePase).orElse(List.of()));
            Map<String, Object> raiz = new TreeMap<>();
            raiz.put("marca", base.nombre());
            raiz.put("desde", desde.toString());
            raiz.put("hasta", hasta.toString());
            Map<String, Object> ordenadas = new TreeMap<>();
            cifras.forEach((k, v) -> ordenadas.put(k, v.stripTrailingZeros().scale() < 0 ? v.setScale(0) : v.stripTrailingZeros()));
            raiz.put("cifras", ordenadas);
            raiz.put("objeciones", objeciones);
            raiz.put("motivosDePase", motivos);
            raiz.put("experimentos", lista.stream().map(e -> e.id() + "|" + e.veredicto()).toList());
            raiz.put("instruccionesVersion", version == null ? "" : version.toString());
            raiz.put("resultadosPrevios", previos);
            return new ContextoDelCoach(base.nombre(), cifras, objeciones, motivos, lista, texto, version, previos, documentosLimpios(marcaId), json.writeValueAsString(raiz));
        });
    }

    /** Privacidad (FR-35): lo que tenga un celular, un correo o un documento no sale hacia el modelo; se omite entero (enmascararlo corrompería el «antes» del cambio). */
    private List<DocumentosDelAgente.Doc> documentosLimpios(UUID marcaId) {
        return documentos.activos(marcaId).stream()
                .filter(d -> !DatosPersonales.contieneOdocumento(d.titulo()) && !DatosPersonales.contieneOdocumento(d.texto())).toList();
    }

    private static List<String> limpias(List<String> textos) {
        return textos.stream().filter(t -> !DatosPersonales.contieneOdocumento(t)).toList();
    }

    static String huella(ContextoDelCoach c) {
        return Sha256.sha256(c.json());
    }
}
