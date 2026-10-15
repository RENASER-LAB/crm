import { describe, expect, it } from 'vitest';
import { canalDe, chipDeRed, esDeRed, motivoVentanaDeRed, vinoDe } from './conversacion-red';
import type { ConversacionConRed } from './conversacion-red';

const base = { conversation_id: 'x', interlocutor: 'ig1', state: 'TOMADA', revision: 1 } as const;
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();

describe('conversacion-red', () => {
  it('una conversación sin canal es de WhatsApp: sin chip ni «Vino de»', () => {
    const c = { ...base } as ConversacionConRed;
    expect(canalDe(c)).toBe('whatsapp');
    expect(esDeRed(c)).toBe(false);
    expect(chipDeRed(c)).toBeNull();
    expect(vinoDe(c)).toBeNull();
    expect(motivoVentanaDeRed({ ...c, window_until: enHoras(-30) }, Date.now())).toBeNull();
  });

  it('el chip dice la red y la cuenta, venga como texto o como objeto', () => {
    expect(chipDeRed({ ...base, canal: 'instagram', red: '@renaser' } as ConversacionConRed)).toEqual({ canal: 'instagram', texto: 'Instagram · @renaser' });
    expect(chipDeRed({ ...base, red: { red: 'Messenger', usuario: 'Renaser Consulting' } } as ConversacionConRed)).toEqual({ canal: 'messenger', texto: 'Messenger · @Renaser Consulting' });
    expect(chipDeRed({ ...base, canal: 'tiktok' } as ConversacionConRed)?.texto).toBe('TikTok');
  });

  it('«Vino de» junta comentario, publicación y regla; sin datos no sale', () => {
    const c = { ...base, canal: 'instagram', origen: { tipo: 'comentario', comentario: 'CATÁLOGO', publicacion_titulo: 'Reel del 12/10', regla_nombre: 'Catálogo octubre' } } as ConversacionConRed;
    expect(vinoDe(c)).toMatchObject({ titulo: 'Vino de un comentario', comentario: 'CATÁLOGO', publicacion: 'Reel del 12/10', regla: 'Catálogo octubre' });
    expect(vinoDe({ ...base, canal: 'instagram', origen: {} } as ConversacionConRed)).toBeNull();
  });

  it('con la ventana cerrada explica que la red no tiene plantillas; abierta no dice nada', () => {
    const cerrada = { ...base, canal: 'instagram', window_until: enHoras(-2) } as ConversacionConRed;
    const msg = motivoVentanaDeRed(cerrada, Date.now())!;
    expect(msg).toContain('Instagram no permite escribirle');
    expect(msg).not.toContain('plantilla');
    expect(motivoVentanaDeRed({ ...cerrada, window_until: enHoras(5) }, Date.now())).toBeNull();
  });
});
