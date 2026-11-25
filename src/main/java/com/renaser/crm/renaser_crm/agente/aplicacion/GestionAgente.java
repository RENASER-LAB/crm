package com.renaser.crm.renaser_crm.agente.aplicacion;

import com.renaser.crm.renaser_crm.agente.dominio.TextosDelAgente;
import com.renaser.crm.renaser_crm.agente.dominio.VersionDelAgente;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las instrucciones y los textos del agente de una marca, con versiones (spec 041, C-02, FR-07 a FR-09). Guardar crea la versión 1, 2, 3...
 * y nunca pisa otra: quien guarda dice sobre qué versión trabajaba ({@code versionBase}) y, si ya no es la vigente, 409. Volver atrás es crear
 * una versión nueva que copia la elegida. Una marca sin versiones no tiene agente: todo vacío.
 */
@Service
public class GestionAgente {

    /** Lo vigente y la lista de versiones. {@code version} es nula si la marca no tiene agente. */
    public record Vigente(Integer version, String instrucciones, Map<String, String> textos, List<VersionDelAgente> versiones) {
    }

    private final RepositorioDeAgente repositorio;
    private final ConsultaDeMarcas marcas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionAgente(RepositorioDeAgente repositorio, ConsultaDeMarcas marcas, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public Vigente ver(UUID marcaId) {
        existente(marcaId);
        return vigente(marcaId);
    }

    /** @param versionBase la versión que la persona estaba viendo; {@code null} si todavía no había ninguna */
    @Transactional
    public Vigente guardar(UUID marcaId, Integer versionBase, String instrucciones, Map<String, String> textos, String actor) {
        activa(marcaId);
        String limpias = instrucciones == null ? "" : instrucciones.strip();
        if (limpias.codePointCount(0, limpias.length()) > VersionDelAgente.INSTRUCCIONES_MAXIMO) {
            throw invalido("Las instrucciones tienen hasta " + VersionDelAgente.INSTRUCCIONES_MAXIMO + " caracteres.");
        }
        Map<String, String> limpios;
        try {
            limpios = TextosDelAgente.validar(textos);
        } catch (TextosDelAgente.VariableDesconocida e) {
            throw new RechazoConCodigoException(422, "variable_desconocida", e.getMessage());
        } catch (IllegalArgumentException e) {
            throw invalido(e.getMessage());
        }
        return crear(marcaId, versionBase, limpias, limpios, null, actor, Acciones.AGENTE_VERSION_CREADA);
    }

    /** Vuelve a la versión {@code n}: crea una versión nueva con su mismo contenido. */
    @Transactional
    public Vigente restaurar(UUID marcaId, int n, String actor) {
        activa(marcaId);
        VersionDelAgente origen = repositorio.version(marcaId, n)
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa versión no existe en la marca."));
        return crear(marcaId, repositorio.versionVigente(marcaId).orElse(null), origen.instrucciones(), origen.textos(), n, actor,
                Acciones.AGENTE_VERSION_RESTAURADA);
    }

    private Vigente crear(UUID marcaId, Integer versionBase, String instrucciones, Map<String, String> textos, Integer restauradaDe,
                          String actor, String accion) {
        Integer vigente = repositorio.versionVigente(marcaId).orElse(null);
        if (!java.util.Objects.equals(vigente, versionBase)) throw desactualizada();
        int numero = (vigente == null ? 0 : vigente) + 1;
        try {
            repositorio.insertarVersion(new VersionDelAgente(Uuid7.nuevo(), marcaId, numero, instrucciones, textos, restauradaDe, actor,
                    reloj.instant()));
        } catch (DuplicateKeyException e) {
            throw desactualizada();
        }
        // El detalle no lleva el texto de las instrucciones: solo qué versión nació y de cuál viene.
        auditoria.registrar(actor, accion, "marca", marcaId, null,
                "marca=" + marcaId + "; version=" + numero + (restauradaDe == null ? "" : "; restauradaDe=" + restauradaDe));
        return vigente(marcaId);
    }

    private Vigente vigente(UUID marcaId) {
        List<VersionDelAgente> versiones = repositorio.versiones(marcaId);
        Integer vigente = repositorio.versionVigente(marcaId).orElse(null);
        if (vigente == null) return new Vigente(null, "", TextosDelAgente.vacios(), List.of());
        VersionDelAgente v = versiones.stream().filter(x -> x.version() == vigente).findFirst().orElseThrow();
        return new Vigente(vigente, v.instrucciones(), v.textos(), versiones);
    }

    private ConsultaDeMarcas.Datos existente(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private void activa(UUID marcaId) {
        if (existente(marcaId).archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar su agente.");
        }
    }

    private static RechazoConCodigoException desactualizada() {
        return new RechazoConCodigoException(409, "version_desactualizada",
                "Otra persona guardó antes que tú. Vuelve a abrir el agente para ver la versión nueva.");
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(422, "agente_invalido", mensaje);
    }
}
