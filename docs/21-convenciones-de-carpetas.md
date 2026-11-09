# Convenciones de carpetas (spec 027)

Una regla para los tres proyectos: **el código se agrupa por lo que hace el negocio (módulo o pantalla), y dentro de cada
grupo por capa**. Un archivo nuevo va donde lo buscaría quien conoce el negocio, no donde lo buscaría quien conoce el framework.

## CRM (`src/main/java/com/renaser/crm/renaser_crm/`)

Cada módulo es una carpeta `<modulo>/` con un `package-info.java` (`@ApplicationModule`) y, según lo que necesite, estas capas
(nombres en español):

| Carpeta | Qué lleva | Qué no lleva |
|---|---|---|
| `dominio/` | reglas puras: entidades de negocio, estados, cálculos | Spring, JPA, SQL, HTTP |
| `aplicacion/` | un caso de uso por clase (orquesta dominio y puertos) | SQL suelto, `@RestController` |
| `infraestructura/` | SQL, clientes HTTP, adaptadores de los puertos | reglas de negocio |
| `web/` | controladores y DTO de **su** API | lógica que otro módulo necesite |

- Lo compartido va en `shared/`; los puertos entre módulos, en `shared/ports`. Un módulo no importa las tripas de otro:
  lo que otro módulo use vive en el paquete raíz del módulo o en un paquete expuesto con `@NamedInterface`.
- **Un controlador vive en el módulo dueño del dato** que sirve, no en un paquete horizontal. Sus servicios, lectores y DTO
  privados se mueven con él (misma carpeta `web/`); si los usa más de un módulo, van a `shared/`.
- Transversales (`ManejadorDeErrores`, `CorsConfig`, `SpaFallbackConfig`) se quedan en `api/`. El paquete `api/` es la
  salida del plan: solo debe quedar lo que aún no tiene dueño claro.
- Los módulos que hoy usan `application/domain/infrastructure` (`whatsapp`, `scheduling`) o `infra` (`interesados`) se
  renombran cuando se toquen, no antes.

Ejemplo (nombres ilustrativos):

```
pagos/
  package-info.java        @ApplicationModule(displayName = "Pagos")
  dominio/                 EstadoDePago, ReglasDeReembolso
  aplicacion/              ConfirmarPago, ReembolsarPago
  infraestructura/         PagosJdbc, NiubizCliente
  web/                     PagosController, PagoRequest
```

## Bot (`conversation-service/src/renaser_conversacion/`)

- `dominio/`: reglas de la conversación, sin SQL ni HTTP.
- `infraestructura/`: repositorios (SQL) y clientes externos.
- `api/`: rutas FastAPI y sus esquemas.
- `workers/`: tareas en segundo plano.

## Consola (`crm-ui/src/app/`)

- `core/`: servicios y clientes de la API, guardas, modelos.
- `features/<pantalla>/`: cada pantalla con sus componentes, plantillas y estilos.
- `shared/`: componentes y utilidades que usan varias pantallas.
- Un archivo de más de ~800 líneas se parte (por subcomponente o por servicio); no se agrega más a uno que ya pasó el límite.
