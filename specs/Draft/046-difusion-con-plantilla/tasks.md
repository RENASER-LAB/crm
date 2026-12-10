# Tareas · 046 Difusión con plantilla

Reglas para cada tarea:
- TDD: primero la prueba que falla. Un commit por tarea, en español y sin atribución.
- Nada fuera del alcance. Prohibidos `landing-service/` y postulantes.
- Puertos 5433, 5434, 8080 y 4200 prohibidos. Se prueba en 15434 y 15435.

## Bot (agente B) · carpeta `conversation-service/`

- [ ] **B-01** `migrations/045_difusion_envio.sql` e `infraestructura/difusiones.py`. Prueba: la migración corre dos
  veces sin error y respeta el UNIQUE.
- [ ] **B-02** `SolicitudDifusion`, `ConsentimientoDifusion` y `ResultadoDifusion` en `dominio/contratos.py`. Prueba:
  rechaza un origen desconocido y una variable vacía.
- [ ] **B-03** `dominio/difusion.py`. Pruebas de integración (15434):
  - envía la plantilla MARKETING con autorización CAMPANA y la evidencia (AC-04);
  - sin evidencia, RECHAZADO `sin_permiso` (AC-05);
  - con la baja, SUPRIMIDO;
  - la misma clave dos veces envía uno solo, y un cuerpo distinto con la misma clave da `idempotencia_conflicto`
    (AC-06);
  - plantilla no aprobada: «Falta la plantilla en la cuenta de X»;
  - el calendario de contacto devuelve `retry_after`.
- [ ] **B-04** `POST /v1/difusion` y `contracts/openapi-chatbot-integration.yaml`. Prueba: 403 sin credencial de
  servicio, 422 si la clave no coincide, y la prueba de contrato del OpenAPI.

## CRM (agente C) · carpeta `src/`

- [ ] **C-01** Dependencia `fastexcel-reader` 0.19.0 y `difusiones/infraestructura/LectorDeExcel`. Prueba: lee un
  `.xlsx` de ejemplo de `src/test/resources/difusiones/` y rechaza un `.xls` con un mensaje claro.
- [ ] **C-02** Dominio puro: `ColumnasDeLista`, `AceptoSi`, `PublicoDeDifusion` y `ValoresDeVariables`. Pruebas
  unitarias de FR-002, FR-003, FR-007, FR-009 y FR-011.
- [ ] **C-03** `V78__difusiones.sql`, `DifusionesJdbc` e `ImportarLista` (simular y guardar). Extrae a `shared/` el
  lector CSV de `ImportarClientes` sin cambiar su comportamiento: sus pruebas siguen verdes. IT: AC-01.
- [ ] **C-04** Público con listas e inscritos antiguos (`asistente` + `consentimiento` vigente) y vista previa con
  motivos. IT: AC-02 y AC-03, con un evento gratuito y uno de pago.
- [ ] **C-05** `DifusionAlBot` (cliente del bot), `ConfirmarDifusion`, `EnviarDifusiones` y
  `ProgramadorDifusiones`, sobre el patrón de `invitaciones`. IT con el bot falso: tandas de 20, reintento con la
  misma clave y reprogramación por calendario. AC-06.
- [ ] **C-06** `DifusionesController`, `contracts/openapi-crm.yaml` e interruptor `RENASER_DIFUSIONES_HABILITADO`
  (en `false`) en `deploy/compose.yaml`. IT: solo las plantillas APROBADA de la cuenta (AC-07) y el mismo rol que
  la edición de eventos.

## Consola (agente U) · carpeta `crm-ui/`

- [ ] **U-01** `core/difusiones/difusiones-api.ts` con sus pruebas, contra el contrato de C-06.
- [ ] **U-02** `features/difusiones/importar-lista`: subir el archivo, ver el informe y confirmar.
- [ ] **U-03** `features/difusiones/nueva-difusion`: número, plantilla, público, variables, cifra grande, burbuja y
  diálogo, con el movimiento de la 034.
- [ ] **U-04** `difusiones-page`, `resultado-difusion` (cuatro cifras que se refrescan), la ruta y la entrada del menú.

## Integración (orquestador)

- [ ] **E-01** Escenario `difusion` en `conversation-service/tools/probar_integracion_crm.py`: AC-01 a AC-08 con
  HTTP real entre el CRM y el bot.
- [ ] **E-02** Playwright `e2e/playwright/tests/difusiones.spec.ts`, registrado con `.arnes/chequear-playwright.sh`.
- [ ] **Z-01** Verificador independiente, suites completas por partes con `pesado.sh` y E2E. Luego el PR que
  reemplaza al #116.
