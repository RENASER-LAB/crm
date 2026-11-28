package com.renaser.crm.renaser_crm.clientes.aplicacion;

import com.renaser.crm.renaser_crm.clientes.dominio.ClienteDeMarca;
import com.renaser.crm.renaser_crm.clientes.dominio.OrigenDeCliente;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.ClienteCambiado;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La marca «Cliente» (spec 040, C8, FR-34 y FR-35): ponerla, actualizarla y quitarla. Cada cambio escribe su fila de {@code cliente_sync} <b>en la
 * misma transacción</b> (el bot se entera aunque no responda ahora) y queda en la auditoría con el actor. Ningún pago, inscripción ni asistencia la
 * pone por su cuenta, salvo el pago de una campaña que lo pide ({@link ClienteAlPagar}). Quitarla no borra nada más de la persona.
 */
@Service
public class GestionClientes {

    public static final int TAMANO_PAGINA = 20;

    public record Pagina(List<ClienteDeMarca> items, int pagina, int tamano, long total) {
    }

    private final RepositorioDeClientes repositorio;
    private final ConsultaDeMarcas marcas;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher eventos;
    private final Clock reloj;

    public GestionClientes(RepositorioDeClientes repositorio, ConsultaDeMarcas marcas, AuditoriaService auditoria,
                           ApplicationEventPublisher eventos, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.auditoria = auditoria;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public Pagina listar(UUID marcaId, String q, int pagina) {
        existente(marcaId);
        int p = Math.max(pagina, 0);
        return new Pagina(repositorio.deLaMarca(marcaId, q, p * TAMANO_PAGINA, TAMANO_PAGINA), p, TAMANO_PAGINA, repositorio.contarDeLaMarca(marcaId, q));
    }

    @Transactional(readOnly = true)
    public List<ClienteDeMarca> dePersona(String telefono) {
        return repositorio.dePersona(telefono);
    }

    /** Pone (o actualiza) la marca de una persona. El programa y la fecha se validan aquí; el teléfono ya viene normalizado. */
    @Transactional
    public ClienteDeMarca poner(UUID marcaId, String telefono, String programa, LocalDate compradoEn, String nota, OrigenDeCliente origen,
                                UUID campanaId, String actor) {
        if (existente(marcaId).archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar sus clientes.");
        }
        String limpio = validarPrograma(programa);
        LocalDate fecha = validarFecha(compradoEn);
        String notaLimpia = nota == null || nota.isBlank() ? null : nota.strip();
        if (notaLimpia != null && notaLimpia.codePointCount(0, notaLimpia.length()) > ClienteDeMarca.NOTA_MAXIMA) {
            throw invalido("La nota tiene hasta " + ClienteDeMarca.NOTA_MAXIMA + " caracteres.");
        }
        Instant ahora = reloj.instant();
        var actual = repositorio.cliente(marcaId, telefono, limpio);
        ClienteDeMarca resultado;
        if (actual.isPresent()) {
            var a = actual.get();
            // Un pago nuevo no reescribe lo que ya se sabía de quien ya era cliente: conserva la fecha original y su nota.
            boolean alPagar = origen == OrigenDeCliente.PAGO;
            LocalDate fechaFinal = alPagar && a.compradoEn() != null ? a.compradoEn() : fecha;
            String notaFinal = alPagar && notaLimpia == null ? a.nota() : notaLimpia;
            resultado = new ClienteDeMarca(a.id(), marcaId, telefono, limpio, fechaFinal, notaFinal, a.origen(), a.campanaId(), a.creadoPor(), a.creadaEn(), ahora);
            repositorio.actualizar(resultado);
        } else {
            resultado = new ClienteDeMarca(Uuid7.nuevo(), marcaId, telefono, limpio, fecha, notaLimpia, origen, campanaId, actor, ahora, ahora);
            repositorio.insertar(resultado);
        }
        avisarAlBot(marcaId, telefono, limpio, "ALTA", resultado.compradoEn(), ahora);
        auditoria.registrar(actor, Acciones.CLIENTE_PUESTO, "cliente", resultado.id(), null, "marca=" + marcaId + "; programa=" + limpio + "; origen="
                + resultado.origen() + "; telefono=" + Telefonos.enmascarar(telefono));
        return resultado;
    }

    /** Quita la marca; la persona vuelve a ser lead. @throws RecursoNoEncontradoException si esa fila no es de esa persona */
    @Transactional
    public void quitar(UUID id, String telefono, String actor) {
        ClienteDeMarca c = repositorio.cliente(id).filter(x -> x.telefono().equals(telefono))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe esa marca de cliente para esa persona."));
        repositorio.borrar(id);
        avisarAlBot(c.marcaId(), c.telefono(), c.programa(), "BAJA", c.compradoEn(), reloj.instant());
        auditoria.registrar(actor, Acciones.CLIENTE_QUITADO, "cliente", id, null, "marca=" + c.marcaId() + "; programa=" + c.programa()
                + "; telefono=" + Telefonos.enmascarar(c.telefono()));
    }

    private void avisarAlBot(UUID marcaId, String telefono, String programa, String accion, LocalDate compradoEn, Instant ahora) {
        repositorio.encolar(marcaId, telefono, programa, accion, compradoEn, ahora);
        eventos.publishEvent(new ClienteCambiado(marcaId, telefono, programa, accion, compradoEn));
    }

    String validarPrograma(String programa) {
        String limpio = programa == null ? "" : programa.strip();
        if (limpio.isEmpty() || limpio.codePointCount(0, limpio.length()) > ClienteDeMarca.PROGRAMA_MAXIMO) {
            throw invalido("El programa es obligatorio y tiene hasta " + ClienteDeMarca.PROGRAMA_MAXIMO + " caracteres.");
        }
        return limpio;
    }

    LocalDate validarFecha(LocalDate fecha) {
        if (fecha != null && fecha.isAfter(LocalDate.ofInstant(reloj.instant(), java.time.ZoneId.of("America/Lima")))) {
            throw invalido("La fecha de compra no puede ser futura.");
        }
        return fecha;
    }

    private ConsultaDeMarcas.Datos existente(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(422, "cliente_invalido", mensaje);
    }
}
