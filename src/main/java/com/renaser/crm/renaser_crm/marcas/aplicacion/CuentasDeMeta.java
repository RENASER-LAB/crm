package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.marcas.aplicacion.RepositorioDeMarcas.Cuenta;
import com.renaser.crm.renaser_crm.marcas.aplicacion.RepositorioDeMarcas.TipoDeCuenta;
import com.renaser.crm.renaser_crm.marcas.dominio.Marca;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La vista única de «Cuentas de Meta» y la asignación a una marca (spec 029, reglas 10 y 11). Junta tres orígenes sin
 * duplicar datos: {@code red_cuenta} (páginas e Instagram), {@code cuenta_anuncios} y los números de WhatsApp que lee el bot
 * por el puerto {@link NumerosWhatsApp}. Si el bot no contesta, la vista sale sin números y lo dice.
 */
@Service
public class CuentasDeMeta {

    /** Una fila de la tabla; {@code marcaNombre} es nulo mientras la cuenta está «Sin asignar». */
    public record Fila(Cuenta cuenta, String marcaNombre) {
    }

    public record Vista(List<Fila> filas, boolean whatsappDisponible) {
    }

    private final RepositorioDeMarcas repositorio;
    private final NumerosWhatsApp numeros;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final org.springframework.context.ApplicationEventPublisher eventos;

    public CuentasDeMeta(RepositorioDeMarcas repositorio, NumerosWhatsApp numeros, AuditoriaService auditoria, Clock reloj,
                         org.springframework.context.ApplicationEventPublisher eventos) {
        this.eventos = eventos;
        this.repositorio = repositorio;
        this.numeros = numeros;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public Vista ver() {
        Map<UUID, Marca> marcas = new java.util.HashMap<>();
        repositorio.marcas(true).forEach(m -> marcas.put(m.id(), m));
        List<Cuenta> cuentas = new ArrayList<>(repositorio.cuentasEnElCrm());
        boolean bot = true;
        try {
            Map<UUID, UUID> deNumeros = repositorio.marcasDeNumeros();
            for (NumerosWhatsApp.Numero n : numeros.disponibles()) {
                cuentas.add(new Cuenta(TipoDeCuenta.WHATSAPP, n.cuentaId(), n.numeroVisible(), n.nombre(), n.numeroVisible(),
                        deNumeros.get(n.cuentaId()), n.numeroVisible() == null ? "POR_CONECTAR" : "CONECTADO", false, null));
            }
        } catch (NumerosWhatsApp.NoDisponible e) {
            bot = false;
        }
        List<Fila> filas = cuentas.stream()
                .map(c -> new Fila(c, c.marcaId() == null || !marcas.containsKey(c.marcaId()) ? null : marcas.get(c.marcaId()).nombre()))
                .toList();
        return new Vista(filas, bot);
    }

    /** Asigna la cuenta a una marca activa, o la deja «Sin asignar» con {@code marcaId} nulo. */
    @Transactional
    public void asignar(TipoDeCuenta tipo, UUID cuentaId, UUID marcaId, String actor) {
        String nombreMarca = null;
        if (marcaId != null) {
            Marca marca = repositorio.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
            if (marca.archivada()) {
                throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para asignarle cuentas.");
            }
            nombreMarca = marca.nombre();
        }
        boolean existe = switch (tipo) {
            case FACEBOOK, INSTAGRAM -> repositorio.asignarRed(cuentaId, tipo, marcaId);
            case ANUNCIOS -> repositorio.asignarAnuncios(cuentaId, marcaId);
            case WHATSAPP -> asignarNumero(cuentaId, marcaId);
        };
        if (!existe) throw new RecursoNoEncontradoException("No existe esa cuenta.");
        auditoria.registrar(actor, Acciones.CUENTA_META_ASIGNADA, "cuenta_meta", cuentaId, null,
                "tipo=" + tipo.ruta() + ", marca=" + (nombreMarca == null ? "(sin asignar)" : nombreMarca));
    }

    private boolean asignarNumero(UUID cuentaId, UUID marcaId) {
        try {
            if (numeros.disponibles().stream().noneMatch(n -> n.cuentaId().equals(cuentaId))) return false;
        } catch (NumerosWhatsApp.NoDisponible e) {
            throw new RechazoConCodigoException(503, "bot_no_disponible", "El bot no contesta: no se puede asignar el número ahora.");
        }
        repositorio.asignarNumero(cuentaId, marcaId, reloj.instant());
        // Spec 040 (C8): los clientes del número cambian con su marca; quien los empuja al bot reconcilia ese número.
        eventos.publishEvent(new com.renaser.crm.renaser_crm.shared.events.NumeroDeMarcaCambiado(cuentaId, marcaId));
        return true;
    }
}
