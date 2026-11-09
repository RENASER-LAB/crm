import { describe, expect, it } from 'vitest';
import { chromium } from 'playwright';
import { analizarMedidas, casillaDesalineada, claveImagen, controlesVisuales, deformacion, imagenesRepetidas, medirVisual, recorteArriba, VISTAS } from '../src/revisar/visual.ts';
import { rutaChrome } from '../src/rutas.ts';

const foto = (x: Partial<Parameters<typeof recorteArriba>[0]> = {}) => ({ w: 600, h: 300, nw: 900, nh: 1200, ajuste: 'cover', posY: { valor: 0.5, px: false }, cortePx: 0, ...x });

describe('claves de imagen', () => {
  it('reconoce el mismo original de Astro en todos los tamaños del srcset', () => {
    expect(claveImagen('http://127.0.0.1:4321/_astro/kelin-1.mHtMQMwS_1Rmif4.webp')).toBe('kelin-1.mHtMQMwS');
    expect(claveImagen('/_astro/kelin-1.mHtMQMwS_Y3o7X.webp')).toBe('kelin-1.mHtMQMwS');
    // El hash del original puede traer un guion bajo.
    expect(claveImagen('/_astro/grupal-1.DY_09FDd_Z1sML2M.webp')).toBe('grupal-1.DY_09FDd');
    expect(claveImagen('/medios/kelin-1.webp?v=2')).toBe('kelin-1');
    expect(claveImagen('data:image/svg+xml,%3Csvg%3E')).toBeNull();
  });

  it('marca la misma imagen usada dos veces, pero no las copias de una marquesina', () => {
    const imgs = [
      { src: '/_astro/kelin-1.mHtMQMwS_1Rmif4.webp', copia: false },
      { src: '/_astro/kelin-1.mHtMQMwS_Y3o7X.webp', copia: false },
      { src: '/_astro/grupal-1.DY_09FDd_Z1sML2M.webp', copia: false },
      { src: '/_astro/grupal-1.DY_09FDd_qmeo5.webp', copia: true },
      { src: 'data:image/png;base64,AAAA', copia: false },
      { src: 'data:image/png;base64,AAAA', copia: false },
    ];
    expect(imagenesRepetidas(imgs)).toEqual(['kelin-1.mHtMQMwS']);
  });
});

describe('recortes y deformaciones', () => {
  it('cover centrado en una caja apaisada corta la cabeza; anclado arriba, no', () => {
    // Foto 3:4 en una caja 2:1: se ve 600×800 y sobran 500 px, la mitad arriba.
    expect(recorteArriba(foto())).toBeCloseTo(250 / 800, 3);
    expect(recorteArriba(foto({ posY: { valor: 0, px: false } }))).toBe(0);
    expect(recorteArriba(foto({ posY: { valor: 0.15, px: false } }))).toBeCloseTo(75 / 800, 3);
    expect(recorteArriba(foto({ ajuste: 'contain' }))).toBe(0);
  });

  it('cuenta el corte de un contenedor con overflow hidden', () => {
    expect(recorteArriba(foto({ ajuste: 'contain', h: 400, cortePx: 60 }))).toBeCloseTo(0.15, 3);
  });

  it('una foto con fill que cambia la proporción está deformada', () => {
    expect(deformacion(foto({ ajuste: 'fill' }))).toBeCloseTo(1.667, 2);
    expect(deformacion(foto({ ajuste: 'fill', w: 300, h: 400 }))).toBe(0);
    expect(deformacion(foto())).toBe(0);
  });

  it('casilla desalineada con la primera línea', () => {
    expect(casillaDesalineada({ dy: 7, alto: 18 })).toBe(true);
    expect(casillaDesalineada({ dy: 2, alto: 18 })).toBe(false);
  });

  it('arma los controles (sin bloquear) desde los hallazgos', () => {
    const h = analizarMedidas({
      imagenes: [
        { src: '/_astro/kelin-1.mHtMQMwS_1.webp', fondo: false, ...foto(), copia: false },
        { src: '/_astro/kelin-1.mHtMQMwS_2.webp', fondo: false, ...foto({ posY: { valor: 0, px: false } }), copia: false },
        { src: '/_astro/logo.aaaaaaaa_1.webp', fondo: false, ...foto(), copia: false },
      ],
      casillas: [{ texto: 'Acepto la política de privacidad', dy: 8, alto: 18 }], textoCortado: ['DA EL PRIMER PASO'], ancho: 1500,
    }, 'landing', 'escritorio', new Set(['kelin-1']));
    expect(h.repetidas).toEqual(['kelin-1']);
    // El logo no es foto de persona: su recorte no cuenta.
    expect(h.recortadas.map(r => r.nombre)).toEqual(['kelin-1']);
    const cs = controlesVisuales([h]);
    expect(cs.find(c => c.id === 'imagenes_repetidas')).toMatchObject({ ok: false, detalle: expect.stringContaining('landing (escritorio): se repite kelin-1') });
    expect(cs.find(c => c.id === 'fotos_recortadas')?.ok).toBe(false);
    expect(cs.find(c => c.id === 'texto_cortado')?.detalle).toContain('DA EL PRIMER PASO');
    expect(cs.find(c => c.id === 'casillas')?.detalle).toContain('más abajo (8 px)');
    expect(cs.find(c => c.id === 'escritorio_scroll')?.detalle).toContain('1500');
  });
});

describe('medidas en un Chromium de verdad', () => {
  it('detecta la foto repetida, el texto encajonado quieto (no la marquesina que se mueve) y la casilla corrida', async () => {
    const browser = await chromium.launch({ executablePath: rutaChrome() });
    try {
      const ctx = await browser.newContext(VISTAS.escritorio);
      const page = await ctx.newPage();
      // Las imágenes en data: no tienen clave: se sirven por ruta (una de 1×1 basta para la repetición).
      const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
      await page.route('**/medios/**', r => r.fulfill({ body: png, contentType: 'image/png' }));
      await page.route('http://prueba.local/', r => r.fulfill({ contentType: 'text/html', body: `<!doctype html><html lang="es"><head><meta charset="utf-8"></head><body style="margin:0">
        <img id="a" src="/medios/kelin-1.webp" alt="" style="width:600px;height:200px;object-fit:cover">
        <img src="/medios/kelin-1.webp" alt="" style="width:200px;height:200px">
        <div style="width:300px;overflow:hidden;border:1px solid"><h2 style="white-space:nowrap;font-size:80px;margin:0">DA EL PRIMER PASO ↗</h2></div>
        <div style="width:300px;overflow:hidden"><div style="display:flex;width:max-content;animation:pasa 8s linear infinite"><span style="font-size:80px;white-space:nowrap">MUÉVETE MUÉVETE</span></div></div>
        <style>@keyframes pasa { to { transform: translateX(-50%) } }</style>
        <label style="display:flex;align-items:flex-start;font-size:14px;line-height:1.2;width:300px"><input type="checkbox" style="width:20px;height:20px;margin:12px 0 0"><span>Acepto la política de privacidad y que me contacten por WhatsApp sobre este evento.</span></label>
        <label style="display:flex;align-items:flex-start;font-size:14px;line-height:20px;width:300px"><input type="checkbox" style="width:20px;height:20px;margin:0"><span>Bien alineada con su primera línea de texto aunque tenga dos líneas.</span></label>
      </body></html>` }));
      await page.goto('http://prueba.local/');
      const m = await medirVisual(page);
      expect(imagenesRepetidas(m.imagenes)).toEqual(['kelin-1']);
      expect(m.textoCortado).toEqual(['DA EL PRIMER PASO ↗']);
      const malas = m.casillas.filter(casillaDesalineada);
      expect(malas.map(c => c.texto)).toEqual([expect.stringContaining('Acepto la política')]);
      await ctx.close();
    } finally { await browser.close(); }
  }, 60_000);
});
