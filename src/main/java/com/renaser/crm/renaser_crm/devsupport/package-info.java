/**
 * Stand-ins TEMPORALES de los puertos de P2, para que P1 pueda construirse y demostrarse sin
 * esperar a que el dominio exista.
 *
 * <p><b>Este paquete se borra cuando P2 entregue.</b> Nada de aquí es negocio: son las
 * versiones mínimas que el plan de integración llama «fakes de la hora 0»
 * ({@code AllowAllPolicyGate}, {@code FakeEventConfigSource}) más los tres puertos que P1
 * detectó que faltaban ({@code MessagingContextSource}, {@code TicketAssetSource},
 * {@code AgentActionSink}).
 *
 * <p>Dos salvaguardas para que no se cuelen en producción:
 * <ul>
 *   <li>{@code @Profile({"dev","demo","test"})}: fuera de esos perfiles ni se cargan;</li>
 *   <li>{@code @ConditionalOnMissingBean} desde una auto-configuración, que se evalúa
 *       <i>después</i> del escaneo: en cuanto P2 registre su bean real, el stub desaparece
 *       solo, sin tocar una línea.</li>
 * </ul>
 *
 * <p>Si en el perfil de producción falta un bean de P2, la aplicación <b>no arranca</b>. Es lo
 * correcto: es preferible a arrancar con un gate que autoriza todo.
 */
package com.renaser.crm.renaser_crm.devsupport;
