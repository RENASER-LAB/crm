/**
 * Clientes por marca (spec 040, C8): quién ya compró un programa de la marca. La marca «Cliente» la pone una persona (a mano en la ficha, importando
 * un CSV) o el pago confirmado de una campaña que lo pide; no hay otra regla automática. Cada alta o baja queda en {@code cliente_sync} en la misma
 * transacción y el bot recibe una copia de lectura ({@code POST /v1/clientes/aplicar}): el bot nunca decide quién es cliente.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Clientes por marca")
package com.renaser.crm.renaser_crm.clientes;
