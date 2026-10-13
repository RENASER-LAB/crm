import { describe, expect, it } from 'vitest';
import { digitosWhatsApp, esGrupoWhatsApp, fechaCorta, fechaLarga, hora12, precioTexto, urlInsercion, urlWhatsApp } from './formato';

const sinDuros = (s: string) => s.replace(/ /g, ' ');

describe('fechas y horas (es-PE, Lima)', () => {
  it('fecha larga sin coma', () => expect(fechaLarga('2026-11-14')).toBe('sábado 14 de noviembre'));
  it('fecha corta sin puntos', () => expect(fechaCorta('2026-11-14')).toBe('sáb 14 nov'));
  it('no cambia de día por la zona del servidor', () => {
    const tz = process.env.TZ; process.env.TZ = 'Pacific/Kiritimati';
    expect(fechaLarga('2026-01-01')).toBe('jueves 1 de enero');
    process.env.TZ = tz;
  });
  it('horas en formato de 12', () => {
    expect(sinDuros(hora12('18:00'))).toBe('6:00 p. m.');
    expect(sinDuros(hora12('09:05'))).toBe('9:05 a. m.');
    expect(sinDuros(hora12('12:30'))).toBe('12:30 p. m.');
    expect(sinDuros(hora12('00:15'))).toBe('12:15 a. m.');
  });
});

describe('precios', () => {
  it('soles enteros y con decimales', () => {
    expect(sinDuros(precioTexto(150))).toBe('S/ 150');
    expect(sinDuros(precioTexto(150.5))).toBe('S/ 150.50');
    expect(sinDuros(precioTexto(1200, 'USD'))).toBe('US$ 1,200');
  });
  it('cero es gratis', () => expect(precioTexto(0)).toBe('Gratis'));
});

describe('WhatsApp', () => {
  it('agrega el 51 a un celular de 9 dígitos', () => expect(digitosWhatsApp('987 654 321')).toBe('51987654321'));
  it('respeta un número con código de país', () => expect(digitosWhatsApp('+51 987-654-321')).toBe('51987654321'));
  it('rechaza números incompletos', () => { expect(digitosWhatsApp('12345')).toBe(''); expect(urlWhatsApp('', 'hola')).toBe(''); });
  it('arma el link con el mensaje codificado', () =>
    expect(urlWhatsApp('987654321', 'Hola, quiero la Entrada VIP')).toBe('https://wa.me/51987654321?text=Hola%2C%20quiero%20la%20Entrada%20VIP'));
  it('reconoce links de grupo', () => { expect(esGrupoWhatsApp('https://chat.whatsapp.com/C5VrLM4tXOILWN4galh9fb')).toBe(true); expect(esGrupoWhatsApp('https://wa.me/51')).toBe(false); });
});

describe('videos externos', () => {
  it('Vimeo', () => expect(urlInsercion('https://vimeo.com/1202964899')?.embed).toMatch(/^https:\/\/player\.vimeo\.com\/video\/1202964899\?/));
  it('Vimeo ya insertable', () => expect(urlInsercion('https://player.vimeo.com/video/1202965398')?.proveedor).toBe('vimeo'));
  it('YouTube en sus formas', () => {
    for (const u of ['https://youtu.be/dQw4w9WgXcQ', 'https://www.youtube.com/watch?v=dQw4w9WgXcQ', 'https://youtube.com/shorts/dQw4w9WgXcQ'])
      expect(urlInsercion(u)?.embed).toBe('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?autoplay=1&rel=0');
  });
  it('otros links no', () => expect(urlInsercion('https://example.com/video')).toBeNull());
});
