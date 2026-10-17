# Compatibilidad IA — primer incremento

Fecha: 2026-10-02. T001 ejecutada con dobles locales, sin proveedor pagado ni credenciales reales.

| Componente | Versión verificada |
| --- | --- |
| Python | 3.12.14 |
| uv | 0.12.10 |
| pydantic-ai-slim | 2.53.0 |
| FastAPI | 0.142.2 |
| Pydantic | 2.13.5 |
| psycopg | 3.3.6 |

`conversation-service/uv.lock` fija las dependencias; Docker fija los digests de Python/uv.
Ejecución desde `conversation-service/`:

```bash
PYDANTIC_AI_NO_BANNER=1 uv run python tools/compatibilidad_ia.py
```

Resultado: salida estructurada validada, límite de peticiones que impide la llamada y timeout
asíncrono comprobados. `TestModel` devuelve un objeto tipado; `FunctionModel` simula latencia.
`real_model_evaluated=false`. La suite también verifica que el coordinador rechaza una
confirmación comercial inventada aunque el SDK entregue una salida válida.

Decisión: aceptar PydanticAI como implementación del puerto tipado en Python 3.12 para el
incremento local. `MotorPydantic` admite un modelo inyectado y límites por turno; los workers
usan `MotorFake` por defecto. No se ha elegido ni evaluado un proveedor/modelo real, STT ni
tarifas. T040–T043 mantienen pendientes la evaluación de calidad, presupuesto global y
publicación de configuración. No se afirma equivalencia entre el fake y una IA conversacional.

Referencias oficiales consultadas: [dobles de prueba de PydanticAI](https://pydantic.dev/docs/ai/guides/testing/),
[adaptadores de modelos compatibles](https://pydantic.dev/docs/ai/models/openai/) y
[pool de psycopg](https://www.psycopg.org/psycopg3/docs/advanced/pool.html).
Las firmas efectivas se verificaron además en las versiones instaladas.
