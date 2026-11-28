# clientes — «Cliente» por marca (spec 040, C8)

Quién ya compró un programa de la marca. Se marca de tres maneras y **no hay otra regla automática**: a mano en la ficha (`MANUAL`), importando un CSV
(`IMPORTACION`) o por el pago confirmado de una campaña que tiene la opción «marcar como cliente de la marca al confirmarse el pago» (`PAGO`).

- La opción de campaña (`campana.marcar_cliente_al_pagar`): sin valor puesto vale lo que dice el acceso (activada en las de pago, apagada en las gratuitas).
  Solo reacciona a pagos **nuevos**; un reembolso nunca quita al cliente.
- Cada alta o baja escribe `cliente_sync` en la misma transacción y `conversationclient/ClientesConversacion` la empuja al bot
  (`POST /v1/clientes/aplicar`, reintento si el bot cae); asignar o quitar un número reconcilia ese número (`/v1/clientes/reconciliar`), y también al arrancar.
- Importación: solo CSV (UTF-8, `,` o `;`; columnas `telefono`, `programa`, `fecha`, `nombre`), simulación primero, hasta 5 000 filas, sin teléfonos completos
  en el informe. Un `.xlsx` responde 415 pidiendo guardarlo como CSV: leerlo exige `fastexcel-reader`, que espera el OK de Ricardo.
