package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.marcas.dominio.Marca;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crear, editar, archivar y restaurar marcas. No hay «eliminar»: una marca con cuentas (y, desde la fase 2, con eventos)
 * se archiva, y las cuentas que tenía conservan su historial. La auditoría lleva solo el nombre de la marca.
 */
@Service
public class GestionarMarcas {

    private static final String ENTIDAD = "marca";

    /** Una marca con cuántas cuentas tiene asignadas y cuántos eventos (activos y archivados) organiza. */
    public record MarcaConCuentas(Marca marca, int cuentas, int eventos) {

        public MarcaConCuentas(Marca marca, int cuentas) {
            this(marca, cuentas, 0);
        }
    }

    private final RepositorioDeMarcas repositorio;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionarMarcas(RepositorioDeMarcas repositorio, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<MarcaConCuentas> listar(boolean conArchivadas) {
        Map<UUID, Integer> cuentas = repositorio.cuentasPorMarca();
        Map<UUID, Integer> eventos = repositorio.eventosPorMarca();
        return repositorio.marcas(conArchivadas).stream()
                .map(m -> new MarcaConCuentas(m, cuentas.getOrDefault(m.id(), 0), eventos.getOrDefault(m.id(), 0))).toList();
    }

    @Transactional(readOnly = true)
    public MarcaConCuentas detalle(UUID id) {
        Marca m = existente(id);
        return conCuentas(m);
    }

    @Transactional
    public MarcaConCuentas crear(String nombre, String iniciales, String color, String voz, String actor) {
        String limpio = nombreValido(nombre);
        String slug = Marca.slugDe(limpio);
        if (slug.isEmpty()) throw invalido("El nombre necesita letras o números.");
        if (repositorio.marcaPorSlug(slug).isPresent()) {
            throw new RechazoConCodigoException(409, "marca_repetida", "Ya hay una marca con un nombre parecido: " + slug + ".");
        }
        var ahora = reloj.instant();
        String vozLimpia = vozValida(voz);
        Marca m = new Marca(Uuid7.nuevo(), limpio, slug, inicialesValidas(iniciales, limpio),
                colorValido(color, Marca.colorPorDefecto(repositorio.marcas(true).size())), vozLimpia, null, null, ahora, ahora);
        repositorio.insertar(m);
        auditoria.registrar(actor, Acciones.MARCA_CREADA, ENTIDAD, m.id(), null,
                "nombre=" + m.nombre() + (vozLimpia == null ? "" : "; con voz"));
        return new MarcaConCuentas(m, 0);
    }

    @Transactional
    public MarcaConCuentas editar(UUID id, String nombre, String iniciales, String color, String voz, String actor) {
        Marca actual = existente(id);
        String limpio = nombreValido(nombre);
        Marca nueva = actual.conDatos(limpio, inicialesValidas(iniciales, limpio), colorValido(color, actual.color()),
                vozValida(voz), reloj.instant());
        repositorio.actualizar(nueva);
        // La voz es texto libre de la marca: la auditoría dice que cambió, no lo que dice.
        boolean vozCambio = !java.util.Objects.equals(actual.voz(), nueva.voz());
        auditoria.registrar(actor, Acciones.MARCA_ACTUALIZADA, ENTIDAD, id, null,
                "nombre=" + nueva.nombre() + (vozCambio ? "; voz cambiada" : ""));
        return conCuentas(nueva);
    }

    @Transactional
    public MarcaConCuentas archivar(UUID id, String actor) {
        Marca actual = existente(id);
        if (actual.archivada()) return conCuentas(actual);
        Marca nueva = actual.archivada(reloj.instant());
        repositorio.actualizar(nueva);
        auditoria.registrar(actor, Acciones.MARCA_ARCHIVADA, ENTIDAD, id, null, "nombre=" + nueva.nombre());
        return conCuentas(nueva);
    }

    @Transactional
    public MarcaConCuentas restaurar(UUID id, String actor) {
        Marca actual = existente(id);
        if (!actual.archivada()) return conCuentas(actual);
        Marca nueva = actual.restaurada(reloj.instant());
        repositorio.actualizar(nueva);
        auditoria.registrar(actor, Acciones.MARCA_RESTAURADA, ENTIDAD, id, null, "nombre=" + nueva.nombre());
        return conCuentas(nueva);
    }

    private MarcaConCuentas conCuentas(Marca m) {
        return new MarcaConCuentas(m, repositorio.cuentasPorMarca().getOrDefault(m.id(), 0),
                repositorio.eventosPorMarca().getOrDefault(m.id(), 0));
    }

    private Marca existente(UUID id) {
        return repositorio.marca(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private static String nombreValido(String nombre) {
        String limpio = nombre == null ? "" : nombre.strip().replaceAll("\\s+", " ");
        if (limpio.isEmpty()) throw invalido("Falta el nombre de la marca.");
        if (limpio.length() > Marca.NOMBRE_MAXIMO) {
            throw invalido("El nombre puede tener hasta " + Marca.NOMBRE_MAXIMO + " caracteres.");
        }
        return limpio;
    }

    /** Vacía o en blanco es «sin voz». Más de {@value Marca#VOZ_MAXIMA} caracteres se rechaza, no se recorta. */
    private static String vozValida(String voz) {
        String limpia = voz == null ? "" : voz.strip();
        if (limpia.isEmpty()) return null;
        if (limpia.length() > Marca.VOZ_MAXIMA) {
            throw new RechazoConCodigoException(400, "voz_invalida",
                    "La voz puede tener hasta " + Marca.VOZ_MAXIMA + " caracteres.");
        }
        return limpia;
    }

    private static String inicialesValidas(String iniciales, String nombre) {
        String s = iniciales == null || iniciales.isBlank() ? Marca.inicialesDe(nombre) : iniciales.strip().toUpperCase(Locale.ROOT);
        if (s.isEmpty() || s.length() > 3) throw invalido("Las iniciales son de una a tres letras.");
        return s;
    }

    private static String colorValido(String color, String porDefecto) {
        if (color == null || color.isBlank()) return porDefecto;
        if (!Marca.colorValido(color.strip())) throw invalido("El color va como #rrggbb.");
        return color.strip().toLowerCase(Locale.ROOT);
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(422, "marca_invalida", mensaje);
    }
}
