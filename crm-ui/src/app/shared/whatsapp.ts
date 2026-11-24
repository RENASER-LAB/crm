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
 * El texto del enlace de una campaña o una variante: SOLO la frase de entrada (el `saludo_wa`), sin
 * el código (spec 037, A-04). El bot reconoce la campaña por esa frase; el `(c:…)` queda como
 * respaldo interno que ya no se muestra al cliente. Un `(c:…)` pegado a mano al final se quita.
 */
export function textoCampanaPorWhatsApp(saludo: string): string {
  const limpio = saludo.replace(/\s*\(c:[^)]*\)\s*$/i, '').trim();
  return limpio || 'Hola';
}

export function enlaceCampanaPorWhatsApp(saludo: string): string {
  return `https://wa.me/${BOT_WHATSAPP_NUMERO}?text=${encodeURIComponent(textoCampanaPorWhatsApp(saludo))}`;
}

/** Largo mínimo de la frase de entrada para que el bot no la confunda con un saludo cualquiera. */
export const FRASE_MIN = 8;

/** Mensaje de error de la frase, o `null` si sirve. */
export function errorDeFrase(frase: string): string | null {
  return frase.trim().length < FRASE_MIN ? `Usa al menos ${FRASE_MIN} caracteres.` : null;
}

/** El saludo que se propone si nadie escribió uno: «Hola, quiero info de Riqueza · Mié 16». */
export function saludoPorDefecto(nombre: string): string {
  return `Hola, quiero info de ${nombre.trim()}`;
}
