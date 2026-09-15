package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.CheckinManualRequest;
import com.renaser.crm.renaser_crm.api.dto.ClavePublicaResponse;
import com.renaser.crm.renaser_crm.api.dto.ScanRequest;
import com.renaser.crm.renaser_crm.api.dto.ScanResultResponse;
import com.renaser.crm.renaser_crm.shared.ports.TicketSigner;
import com.renaser.crm.renaser_crm.ticketing.CheckinService;
import com.renaser.crm.renaser_crm.ticketing.ResultadoCheckin;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Puerta del evento.
 *
 * <p>{@code /scan} y {@code /scan/lote} responden <b>siempre 200</b>: el resultado va en el cuerpo,
 * porque el escáner necesita distinguir "no válido" de "no pude hablar con el servidor".
 */
@RestController
@RequestMapping("/api/checkin")
public class CheckinController {

    private final CheckinService checkin;
    private final TicketSigner firmante;

    public CheckinController(CheckinService checkin, TicketSigner firmante) {
        this.checkin = checkin;
        this.firmante = firmante;
    }

    @GetMapping("/clave-publica")
    public ClavePublicaResponse clavePublica() {
        return new ClavePublicaResponse("Ed25519", firmante.publicKeyBase64());
    }

    @PostMapping("/scan")
    public ScanResultResponse escanear(@RequestBody ScanRequest peticion) {
        return respuesta(peticion.token(), checkin.escanear(peticion.token(),
                peticion.dispositivoId(), peticion.escaneadoEn()));
    }

    /**
     * Sincronización de la cola offline: un resultado por token, en el mismo orden.
     *
     * <p>Sin validación por elemento: una sola entrada corrupta no puede tumbar la sincronización
     * completa del escáner. Cada token se resuelve por separado y el resultado va en su posición.
     */
    @PostMapping("/scan/lote")
    public List<ScanResultResponse> escanearLote(@RequestBody List<ScanRequest> peticiones) {
        List<ResultadoCheckin> resultados = checkin.escanearLote(peticiones.stream()
                .map(p -> new CheckinService.EntradaLote(p.token(), p.dispositivoId(),
                        p.escaneadoEn()))
                .toList());
        return java.util.stream.IntStream.range(0, peticiones.size())
                .mapToObj(i -> respuesta(peticiones.get(i).token(), resultados.get(i)))
                .toList();
    }

    @PostMapping("/manual")
    public ScanResultResponse manual(@Valid @RequestBody CheckinManualRequest peticion) {
        return respuesta(null, checkin.manual(peticion.asistenteId(), peticion.diaEventoId(),
                peticion.motivo(), peticion.staffUsuario()));
    }

    private ScanResultResponse respuesta(String token, ResultadoCheckin resultado) {
        return new ScanResultResponse(token, resultado.resultado(), resultado.nombre(),
                resultado.diaEventoId(), resultado.primerEscaneo());
    }
}
