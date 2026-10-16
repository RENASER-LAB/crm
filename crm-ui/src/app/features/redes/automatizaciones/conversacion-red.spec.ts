import { describe, expect, it } from 'vitest';
import type { Regla } from '../../../core/redes-auto/tipos';
import { DatosDeRed, canalDe, chipDeRed, esDeRed, motivoVentanaDeRed, vinoDe } from './conversacion-red';

const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();
const ig: DatosDeRed = { canal: 'instagram', red: 'INSTAGRAM', origen: { red: 'INSTAGRAM', usuario: 'renaser', publicacionExterna: 'm1', reglaId: 'r1' } };
const REGLA = { id: 'r1', publicacion_titulo: 'Reel del 12/10', parametros: { palabras: ['catálogo', 'precio'] } } as unknown as Regla;

describe('conversacion-red', () => {
  it('una conversación sin canal es de WhatsApp: sin chip ni «Vino de»', () => {
    const c: DatosDeRed = {};
    expect(canalDe(c)).toBe('whatsapp');
    expect(esDeRed(c)).toBe(false);
    expect(chipDeRed(c)).toBeNull();
    expect(vinoDe(c)).toBeNull();
    expect(motivoVentanaDeRed({ ...c, window_until: enHoras(-30) }, Date.now())).toBeNull();
  });

  it('el chip dice la red y la cuenta', () => {
    expect(chipDeRed(ig)).toEqual({ canal: 'instagram', texto: 'IG · @renaser' });
    // La cuenta que manda el bot gana al origen; el @ de la persona nunca se usa como cuenta.
    expect(chipDeRed({ ...ig, cuenta_usuario: '@escuela_renaser', usuario: 'rosa_ig' })?.texto).toBe('IG · @escuela_renaser');
    expect(chipDeRed({ canal: 'messenger', cuenta_usuario: 'paraisoderenaser' })?.texto).toBe('FB · @paraisoderenaser');
    expect(chipDeRed({ canal: 'instagram', usuario: 'rosa_ig' })?.texto).toBe('IG');
    expect(chipDeRed({ canal: 'tiktok' })?.texto).toBe('TikTok');
    expect(chipDeRed({ red: 'FACEBOOK' })?.texto).toBe('FB');
  });

  it('«Vino de» pone nombre a la regla y la publicación cuando las conoce, y no inventa cuando no', () => {
    expect(vinoDe(ig, [REGLA])).toMatchObject({ titulo: 'Vino de un comentario en Instagram', usuario: '@renaser', publicacion: 'Reel del 12/10', palabras: '«catálogo», «precio»' });
    expect(vinoDe(ig)).toMatchObject({ publicacion: 'una publicación de la cuenta', palabras: null });
    expect(vinoDe({ canal: 'instagram' })).toBeNull();
  });

  it('una conversación de WhatsApp de alguien que vino de una red dice de dónde vino, pero sigue siendo de WhatsApp', () => {
    const wa: DatosDeRed = { canal: 'whatsapp', red: 'INSTAGRAM', origen: { red: 'INSTAGRAM', usuario: 'renaser', publicacionExterna: 'm1', reglaId: 'r1' } };
    expect(esDeRed(wa)).toBe(false);
    expect(chipDeRed(wa)).toBeNull();
    expect(motivoVentanaDeRed({ ...wa, window_until: enHoras(-30) }, Date.now())).toBeNull(); // con plantillas: se puede escribir
    expect(vinoDe(wa, [REGLA])).toMatchObject({ titulo: 'Vino de un comentario en Instagram', usuario: '@renaser' });
  });

  it('los dos avisos de ventana no se contradicen: sin fecha, nunca escribió; con fecha cerrada, pasaron 24 h', () => {
    const m = { canal: 'messenger' } as DatosDeRed;
    // Un mensaje importado de hace 13 minutos abre la ventana humana: no hay aviso.
    expect(motivoVentanaDeRed({ ...m, window_until: enHoras(23.78) }, Date.now())).toBeNull();
    const sin = motivoVentanaDeRed({ ...m, window_until: null }, Date.now())!;
    const cerrada = motivoVentanaDeRed({ ...m, window_until: enHoras(-1) }, Date.now())!;
    expect(sin).toContain('Todavía no hay una ventana abierta');
    expect(sin).not.toContain('Pasaron más de 24 horas');
    expect(cerrada).toContain('Pasaron más de 24 horas');
    expect(cerrada).not.toContain('Todavía no hay una ventana');
  });

  it('con la ventana cerrada explica que la red no tiene plantillas; abierta no dice nada', () => {
    const msg = motivoVentanaDeRed({ ...ig, window_until: enHoras(-2) }, Date.now())!;
    expect(msg).toContain('Instagram no permite escribirle');
    expect(msg).not.toContain('plantilla');
    expect(motivoVentanaDeRed({ ...ig, window_until: enHoras(5) }, Date.now())).toBeNull();
    expect(motivoVentanaDeRed(ig, Date.now())).toContain('Todavía no hay una ventana abierta');
  });
});
