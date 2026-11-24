import { describe, expect, it } from 'vitest';
import {
  enlaceCampanaPorWhatsApp,
  enlaceEntradaPorWhatsApp,
  errorDeFrase,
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
  it('lleva solo la frase de entrada, sin código', () => {
    const enlace = new URL(enlaceCampanaPorWhatsApp('Hola, quiero info de Riqueza'));
    expect(enlace.origin + enlace.pathname).toBe('https://wa.me/51928439930');
    expect(enlace.searchParams.get('text')).toBe('Hola, quiero info de Riqueza');
    expect(enlace.search).not.toContain('c%3A');
  });

  it('quita un código pegado a mano y no deja la frase vacía', () => {
    expect(textoCampanaPorWhatsApp('Hola (c:aaaaaaaa)')).toBe('Hola');
    expect(textoCampanaPorWhatsApp('   ')).toBe('Hola');
  });

  it('exige al menos 8 caracteres en la frase', () => {
    expect(errorDeFrase('Hola')).toContain('8');
    expect(errorDeFrase('   Hola   ')).not.toBeNull();
    expect(errorDeFrase('Quiero mi entrada gratis')).toBeNull();
  });

  it('propone un saludo con el nombre de la campaña', () => {
    expect(saludoPorDefecto(' Riqueza · Mié 16 ')).toBe('Hola, quiero info de Riqueza · Mié 16');
  });
});
