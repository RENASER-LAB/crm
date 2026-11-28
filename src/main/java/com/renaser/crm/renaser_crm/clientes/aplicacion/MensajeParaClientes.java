package com.renaser.crm.renaser_crm.clientes.aplicacion;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** El mensaje que la marca manda a sus clientes (spec 040, FR-40): hasta 600 caracteres con {nombre}, {programa} y {asistente}; vacío = el neutro del bot. */
@Service
public class MensajeParaClientes {

    public static final int MAXIMO = 600;

    private final ConsultaDeMarcas marcas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public MensajeParaClientes(ConsultaDeMarcas marcas, AuditoriaService auditoria, Clock reloj) {
        this.marcas = marcas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public String de(UUID marcaId) {
        marca(marcaId);
        return marcas.mensajeCliente(marcaId).orElse(null);
    }

    @Transactional
    public String guardar(UUID marcaId, String mensaje, String actor) {
        if (marca(marcaId).archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar su mensaje.");
        }
        String limpio = mensaje == null || mensaje.isBlank() ? null : mensaje.strip();
        if (limpio != null && limpio.codePointCount(0, limpio.length()) > MAXIMO) {
            throw new RechazoConCodigoException(422, "mensaje_invalido", "El mensaje para clientes tiene hasta " + MAXIMO + " caracteres.");
        }
        marcas.guardarMensajeCliente(marcaId, limpio, reloj.instant());
        auditoria.registrar(actor, Acciones.MARCA_MENSAJE_CLIENTE_ACTUALIZADO, "marca", marcaId, null, "mensaje=" + (limpio == null ? "neutro" : "propio"));
        return limpio;
    }

    private ConsultaDeMarcas.Datos marca(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }
}
