/** Número del bot de WhatsApp de RENASER (sin «+», como lo pide wa.me). */
export const BOT_WHATSAPP_NUMERO = '51928439930';

/**
 * El enlace para sacar la entrada por WhatsApp. El slug entre paréntesis es lo que el bot usa
 * para saber de qué evento es: si la persona lo borra, el bot no la reconoce.
 */
export function enlaceEntradaPorWhatsApp(slug: string): string {
  const texto = `Hola, quiero mi entrada 🎟️ (${slug})`;
  return `https://wa.me/${BOT_WHATSAPP_NUMERO}?text=${encodeURIComponent(texto)}`;
}

/**
 * El texto del enlace de una campaña o una variante: el saludo (libre, lo edita marketing) y, al
 * final, `(c:<código>)`. Solo ese sufijo es contrato (`contracts/bot-texto-campana.md`): el bot lo
 * lee para llevar a la persona por la ruta de la campaña. El `:` hace que nunca se confunda con el
 * `(slug)` de «Hola, quiero mi entrada».
 */
export function textoCampanaPorWhatsApp(saludo: string, codigo: string): string {
  // Un código pegado a mano al final del saludo no se duplica.
  const limpio = saludo.replace(/\s*\(c:[^)]*\)\s*$/i, '').trim();
  return `${limpio || 'Hola'} (c:${codigo})`;
}

export function enlaceCampanaPorWhatsApp(saludo: string, codigo: string): string {
  return `https://wa.me/${BOT_WHATSAPP_NUMERO}?text=${encodeURIComponent(textoCampanaPorWhatsApp(saludo, codigo))}`;
}

/** El saludo que se propone si nadie escribió uno: «Hola, quiero info de Riqueza · Mié 16». */
export function saludoPorDefecto(nombre: string): string {
  return `Hola, quiero info de ${nombre.trim()}`;
}
