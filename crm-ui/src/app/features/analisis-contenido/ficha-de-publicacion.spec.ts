import { describe, expect, it } from 'vitest';
import { publicacion, reel } from './prueba-datos';
import { publicacionParaFicha } from './ficha-de-publicacion';

describe('publicacionParaFicha', () => {
  it('en Instagram una imagen es un «post» y lo demás conserva su tipo', () => {
    expect(publicacionParaFicha('INSTAGRAM', publicacion({ tipo: 'IMAGEN' })).tipo).toBe('POST');
    expect(publicacionParaFicha('INSTAGRAM', publicacion({ tipo: 'CARRUSEL' })).tipo).toBe('CARRUSEL');
    expect(publicacionParaFicha('INSTAGRAM', reel()).tipo).toBe('REEL');
  });

  it('en Facebook las imágenes y los carruseles son fotos', () => {
    expect(publicacionParaFicha('FACEBOOK', publicacion({ tipo: 'IMAGEN' })).tipo).toBe('FOTO');
    expect(publicacionParaFicha('FACEBOOK', publicacion({ tipo: 'CARRUSEL' })).tipo).toBe('FOTO');
    expect(publicacionParaFicha('FACEBOOK', reel({ tipo: 'VIDEO' })).tipo).toBe('VIDEO');
    expect(publicacionParaFicha('FACEBOOK', reel()).tipo).toBe('REEL');
  });

  it('lleva id, fecha, texto y enlace; sin enlace no inventa uno', () => {
    const f = publicacionParaFicha('INSTAGRAM', publicacion({ enlace: null }));
    expect(f).toMatchObject({ id: 'p-1', publicadaEn: '2026-11-12T15:00:00Z', texto: '5 señales de que necesitas un descanso' });
    expect(f.enlace).toBeUndefined();
  });
});
