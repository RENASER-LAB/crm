package com.renaser.crm.renaser_crm.clientes.web;

import com.renaser.crm.renaser_crm.clientes.aplicacion.GestionClientes;
import com.renaser.crm.renaser_crm.clientes.aplicacion.ImportarClientes;
import com.renaser.crm.renaser_crm.clientes.aplicacion.MensajeParaClientes;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Clientes de una marca para la consola (spec 040, C8): lista con teléfono enmascarado, importación con simulación y mensaje para clientes. */
@RestController
@RequestMapping("/api/admin/marcas/{marcaId}/clientes")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class ClientesController {

    private static final String ACTOR = "CONSOLA";

    private final GestionClientes clientes;
    private final ImportarClientes importacion;
    private final MensajeParaClientes mensaje;
    private final ResolvedorDeContactos contactos;

    public ClientesController(GestionClientes clientes, ImportarClientes importacion, MensajeParaClientes mensaje, ResolvedorDeContactos contactos) {
        this.clientes = clientes;
        this.importacion = importacion;
        this.mensaje = mensaje;
        this.contactos = contactos;
    }

    public record ClienteResponse(UUID id, UUID marcaId, UUID contactoId, String telefono, String programa, LocalDate compradoEn, String nota,
                                  String origen, String creadoPor, Instant creadaEn) {
    }

    public record PaginaResponse(List<ClienteResponse> items, int pagina, int tamano, long total) {
    }

    public record FilaImportada(int fila, String resultado, String motivo, String programa, String telefono) {
    }

    public record InformeResponse(boolean simulacion, int total, int altas, int actualizaciones, int duplicadas, int rechazadas,
                                  List<FilaImportada> filas) {
    }

    public record MensajeRequest(String mensaje) {
    }

    @GetMapping
    public PaginaResponse listar(@PathVariable UUID marcaId, @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int pagina) {
        var p = clientes.listar(marcaId, q, pagina);
        return new PaginaResponse(p.items().stream().map(c -> new ClienteResponse(c.id(), c.marcaId(), contactos.idDe(c.telefono()),
                Telefonos.enmascarar(c.telefono()), c.programa(), c.compradoEn(), c.nota(), c.origen().name(), c.creadoPor(), c.creadaEn())).toList(),
                p.pagina(), p.tamano(), p.total());
    }

    /** Con {@code simular=true} (el valor por defecto) devuelve el informe sin escribir nada. */
    @PostMapping("/importacion")
    public InformeResponse importar(@PathVariable UUID marcaId, @RequestParam(defaultValue = "true") boolean simular,
                                    @RequestParam("archivo") MultipartFile archivo) throws IOException {
        var i = importacion.importar(marcaId, archivo.getOriginalFilename(), archivo.getBytes(), simular, ACTOR);
        return new InformeResponse(i.simulacion(), i.filas(), i.altas(), i.actualizaciones(), i.duplicadas(), i.rechazadas(),
                i.detalle().stream().map(f -> new FilaImportada(f.fila(), f.resultado(), f.motivo(), f.programa(), f.telefono())).toList());
    }

    @GetMapping("/mensaje")
    public MensajeRequest mensaje(@PathVariable UUID marcaId) {
        return new MensajeRequest(mensaje.de(marcaId));
    }

    @PutMapping("/mensaje")
    public MensajeRequest guardarMensaje(@PathVariable UUID marcaId, @RequestBody MensajeRequest c) {
        return new MensajeRequest(mensaje.guardar(marcaId, c.mensaje(), ACTOR));
    }
}
