/**
 * Coach (spec 043, R26 y R27): el informe de los lunes a las 7:00 con hasta 3 cambios exactos (antes y después) a las instrucciones del agente, a
 * un documento del segundo cerebro o a la redacción ganadora de un A/B. <b>Nada cambia sin que quien administra la marca lo apruebe</b>, aprobar
 * crea una versión nueva y cualquier cambio aplicado se revierte con un clic. Las cifras las calcula el CRM; el modelo solo redacta y nunca usa
 * la clave de pago. Todo nace apagado (interruptor por marca y {@code renaser.coach.habilitado}). Habla con los demás módulos solo por puertos
 * de {@code shared.ports}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Coach: informe y cambios")
package com.renaser.crm.renaser_crm.coach;
