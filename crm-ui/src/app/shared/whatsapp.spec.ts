import { describe, expect, it } from 'vitest';
import { enlaceEntradaPorWhatsApp } from './whatsapp';

describe('enlace para sacar la entrada por WhatsApp', () => {
  it('abre el chat del bot con el slug del evento entre paréntesis', () => {
    const enlace = new URL(enlaceEntradaPorWhatsApp('renaser-alto-rendimiento-26'));

    expect(enlace.origin + enlace.pathname).toBe('https://wa.me/51928439930');
    expect(enlace.searchParams.get('text')).toBe('Hola, quiero mi entrada 🎟️ (renaser-alto-rendimiento-26)');
  });
});
