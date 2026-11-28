package com.renaser.crm.renaser_crm.grupos.aplicacion;

import com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion;
import com.renaser.crm.renaser_crm.grupos.dominio.PublicacionDeGrupo;
import com.renaser.crm.renaser_crm.grupos.infraestructura.PublicacionesJdbc;
import com.renaser.crm.renaser_crm.shared.ErroresPorCampoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * La administradora (puesto 1) y el segundo administrador (puesto 2) de cada grupo del catálogo (spec 044, G1, G2, FR-04).
 * El teléfono se normaliza a E.164 con {@link TelefonoNormalizador} y es único dentro del grupo. Al fijar la administradora, las
 * publicaciones que esperaban ({@code SIN_ADMIN}) vuelven a {@code PROGRAMADA}.
 */
@Service
public class AdministradoresDeGrupo {

    static final String ACTOR = "consola";

    /** Lo que llega y lo que se devuelve. {@code activo} ausente = encendido. */
    public record Administrador(int puesto, String nombre, String telefono, Boolean activo) {
    }

    private final PublicacionesJdbc repositorio;
    private final TelefonoNormalizador telefonos;
    private final AuditoriaService auditoria;
    private final TransactionTemplate tx;

    public AdministradoresDeGrupo(PublicacionesJdbc repositorio, TelefonoNormalizador telefonos, AuditoriaService auditoria,
                                  PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.telefonos = telefonos;
        this.auditoria = auditoria;
        this.tx = new TransactionTemplate(transacciones);
    }

    public List<Administrador> de(UUID grupoId) {
        existe(grupoId);
        return repositorio.administradores(grupoId).stream()
                .map(a -> new Administrador(a.puesto(), a.nombre(), a.telefono(), a.activo())).toList();
    }

    /** Reemplaza a los administradores del grupo por los dados (hasta uno por puesto). Idempotente. */
    public List<Administrador> fijar(UUID grupoId, List<Administrador> pedidos) {
        existe(grupoId);
        List<PublicacionesJdbc.Admin> limpios = limpiar(pedidos == null ? List.of() : pedidos);
        tx.executeWithoutResult(estado -> {
            repositorio.reemplazarAdministradores(grupoId, limpios);
            auditoria.registrar(ACTOR, Acciones.ADMINISTRADORES_GRUPO_FIJADOS, "GRUPO_WHATSAPP", grupoId, null,
                    "{\"puestos\":" + limpios.stream().map(PublicacionesJdbc.Admin::puesto).toList() + "}");
            if (repositorio.tieneAdministradora(grupoId)) {
                despertarLasQueEsperaban(grupoId);
            }
        });
        return de(grupoId);
    }

    /** +51987654321 se ve como +51•••••4321: la consola nunca recibe el número completo al leer. */
    public static String enmascarar(String telefono) {
        if (telefono == null || telefono.length() < 8) {
            return "••••";
        }
        return telefono.substring(0, 3) + "•".repeat(telefono.length() - 7) + telefono.substring(telefono.length() - 4);
    }

    private void despertarLasQueEsperaban(UUID grupoId) {
        for (PublicacionDeGrupo p : repositorio.sinAdministradoraDelGrupo(grupoId)) {
            repositorio.actualizar(new PublicacionDeGrupo(p.id(), p.campanaId(), p.grupoId(), p.programadaPara(), p.tipo(),
                    p.redacciones(), p.materialId(), EstadoDePublicacion.PROGRAMADA, p.entregadaEn(), p.recordadaEn(),
                    p.avisadaJefeEn(), p.publicadaEn(), p.publicadaPor(), p.creadaPor(), p.revision() + 1), p.revision());
        }
    }

    private List<PublicacionesJdbc.Admin> limpiar(List<Administrador> pedidos) {
        Map<String, String> errores = new LinkedHashMap<>();
        List<PublicacionesJdbc.Admin> limpios = new ArrayList<>();
        java.util.Set<Integer> puestos = new java.util.HashSet<>();
        java.util.Set<String> numeros = new java.util.HashSet<>();
        if (pedidos.size() > 2) {
            errores.put("administradores", "Son una administradora y un segundo administrador, nada más.");
        }
        for (Administrador a : pedidos) {
            String nombre = a.nombre() == null ? "" : a.nombre().strip().replaceAll("\\s+", " ");
            if (a.puesto() != 1 && a.puesto() != 2) {
                errores.put("puesto", "El puesto es 1 (administradora) o 2 (segundo administrador).");
            } else if (!puestos.add(a.puesto())) {
                errores.put("puesto" + a.puesto(), "Ese puesto está repetido.");
            }
            if (nombre.isEmpty() || nombre.codePointCount(0, nombre.length()) > 80) {
                errores.put("nombre" + a.puesto(), "Escribe el nombre, hasta 80 letras.");
            }
            String telefono = null;
            try {
                telefono = telefonos.normalizar(a.telefono());
            } catch (TelefonoInvalidoException e) {
                errores.put("telefono" + a.puesto(), "Ese teléfono no es válido: escríbelo con su código de país, por ejemplo +51 987 654 321.");
            }
            if (telefono != null && !numeros.add(telefono)) {
                errores.put("telefono" + a.puesto(), "Ese teléfono ya está en este grupo.");
            }
            if (errores.isEmpty()) {
                limpios.add(new PublicacionesJdbc.Admin(a.puesto(), nombre, telefono, a.activo() == null || a.activo()));
            }
        }
        if (!errores.isEmpty()) {
            throw new ErroresPorCampoException(errores);
        }
        return limpios;
    }

    private void existe(UUID grupoId) {
        if (!repositorio.grupoExiste(grupoId)) {
            throw new RecursoNoEncontradoException("Ese grupo ya no existe.");
        }
    }
}
