# scheduling/ — P1

La agenda. **`envio_programado` es la fuente de verdad**: no hay timers en memoria, ni
`Thread.sleep`, ni estado que se pierda al reiniciar.

## API del módulo

`AgendaConsulta` — lectura de la agenda de una persona, para que nadie tenga que alcanzar el
repositorio JPA interno.

## El worker

```
cada ~30 s:
  SELECT ... WHERE estado='PENDIENTE' AND send_at <= now() FOR UPDATE SKIP LOCKED
  UPDATE a PROCESANDO, commit        <- aqui se suelta el bloqueo
  PolicyGate  (dentro de MensajeriaSaliente)
  proveedor
  persistir el resultado
```

`SKIP LOCKED` es lo que garantiza que dos instancias no manden el mismo recordatorio. Un reaper
devuelve a `PENDIENTE` lo que dejó colgado un proceso que murió.

## Las cuatro reglas que no pueden fallar

| Regla | Dónde | Por qué importa |
|---|---|---|
| **Envío tardío**: `send_at` pasado → `now()` | `ProgramacionEscritor` | Quien se registra a 20 min del inicio recibe su QR igual |
| **Idempotencia**: clave única en BD | `envio_programado_uk` | Procesar el mismo evento dos veces no crea dos envíos |
| **Supresión**: al despertar, según el estado | `ReglasSupresion` | No se borra: queda `SUPRIMIDO` con motivo |
| **Cancelación**: `CANCELADO`/`BAJA` → todo lo pendiente | `AgendaService` | Lo ya enviado no se toca |

## Ningún offset está en el código

120, 60, 30, 15 y 60 salen de `EventConfigSource`, que los lee del vault. En la demo esos
mismos campos valen 4, 3, 2 y 1 minutos y el mismo código reproduce el ciclo completo.

`offsetMin`: negativo = antes del inicio del día · positivo = después del fin · 0 = inmediato.
