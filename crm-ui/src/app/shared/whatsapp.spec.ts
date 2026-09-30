import { describe, expect, it } from 'vitest';
import {
  enlaceCampanaPorWhatsApp,
  enlaceEntradaPorWhatsApp,
  saludoPorDefecto,
  textoCampanaPorWhatsApp,
} from './whatsapp';

describe('enlace para sacar la entrada por WhatsApp', () => {
  it('abre el chat del bot con el slug del evento entre paréntesis', () => {
    const enlace = new URL(enlaceEntradaPorWhatsApp('renaser-alto-rendimiento-26'));

    expect(enlace.origin + enlace.pathname).toBe('https://wa.me/51928439930');
    expect(enlace.searchParams.get('text')).toBe('Hola, quiero mi entrada 🎟️ (renaser-alto-rendimiento-26)');
  });
});

describe('enlace de WhatsApp de una campaña', () => {
  it('pone el saludo editable y el código al final como (c:<código>)', () => {
    const enlace = new URL(enlaceCampanaPorWhatsApp('Hola, quiero info de Riqueza', '7k2m9qxa'));
    expect(enlace.origin + enlace.pathname).toBe('https://wa.me/51928439930');
    expect(enlace.searchParams.get('text')).toBe('Hola, quiero info de Riqueza (c:7k2m9qxa)');
  });

  it('el texto casa con el patrón del bot y nunca con el del slug', () => {
    const texto = textoCampanaPorWhatsApp('Hola', '7k2m9qxa');
    expect(texto).toMatch(/\(c:([0-9a-hjkmnp-tv-z]{8})\)/i);
    expect(texto).not.toMatch(/\(([a-z0-9]+(?:-[a-z0-9]+)*)\)/);
  });

  it('no duplica un código pegado a mano y no deja el saludo vacío', () => {
    expect(textoCampanaPorWhatsApp('Hola (c:aaaaaaaa)', '7k2m9qxa')).toBe('Hola (c:7k2m9qxa)');
    expect(textoCampanaPorWhatsApp('   ', '7k2m9qxa')).toBe('Hola (c:7k2m9qxa)');
  });

  it('propone un saludo con el nombre de la campaña', () => {
    expect(saludoPorDefecto(' Riqueza · Mié 16 ')).toBe('Hola, quiero info de Riqueza · Mié 16');
  });
});
