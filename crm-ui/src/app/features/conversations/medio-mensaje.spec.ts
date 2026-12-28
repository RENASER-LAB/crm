import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { MedioMensaje } from './medio-mensaje';

const URL_BASE = '/api/bandeja/conversaciones/c1/mensajes/m1/medio';

function mensaje(content: Record<string, unknown>, direction: 'ENTRANTE' | 'SALIENTE' = 'ENTRANTE'): MensajeBandeja {
  return { message_id: 'm1', sequence: 1, direction, content, occurred_at: '2026-12-10T15:00:00Z', source: 'WHATSAPP' };
}

describe('MedioMensaje', () => {
  let f: ComponentFixture<MedioMensaje>;
  const el = () => f.nativeElement as HTMLElement;

  function pintar(m: MensajeBandeja, leyenda: string | null = null) {
    f = TestBed.createComponent(MedioMensaje);
    f.componentRef.setInput('conversacionId', 'c1');
    f.componentRef.setInput('mensaje', m);
    f.componentRef.setInput('leyenda', leyenda);
    f.detectChanges();
  }
  beforeEach(() => TestBed.configureTestingModule({}));
  afterEach(() => vi.unstubAllGlobals());
  /** Falla la imagen, y el CRM contesta eso al preguntarle. */
  async function fallar(estado: number | 'sin red'): Promise<void> {
    vi.stubGlobal('fetch', vi.fn(() => (estado === 'sin red' ? Promise.reject(new TypeError()) : Promise.resolve(new Response(null, { status: estado })))));
    el().querySelector('img')!.dispatchEvent(new Event('error'));
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  }

  it('imagen: miniatura perezosa con la URL del CRM y un alt en llano', () => {
    pintar(mensaje({ type: 'image', image: { id: 'x' } }));
    const img = el().querySelector<HTMLImageElement>('img.miniatura')!;
    expect(img.getAttribute('src')).toBe(URL_BASE);
    expect(img.getAttribute('loading')).toBe('lazy');
    expect(img.alt).toBe('Imagen enviada por la persona');
  });

  it('imagen con leyenda: el alt es la leyenda', () => {
    pintar(mensaje({ type: 'image', image: { id: 'x', caption: 'Mi voucher' } }), 'Mi voucher');
    expect(el().querySelector<HTMLImageElement>('img.miniatura')!.alt).toBe('Mi voucher');
  });

  it('tocar la miniatura la abre grande en un diálogo y se cierra', () => {
    pintar(mensaje({ type: 'image', image: { id: 'x' } }));
    expect(el().querySelector('[role="dialog"]')).toBeNull();
    el().querySelector<HTMLButtonElement>('button.ampliar')!.click();
    f.detectChanges();
    expect(el().querySelector('[role="dialog"] img.grande')?.getAttribute('src')).toBe(URL_BASE);
    el().querySelector<HTMLButtonElement>('button.cerrar')!.click();
    f.detectChanges();
    expect(el().querySelector('[role="dialog"]')).toBeNull();
  });

  it('sticker: imagen sin marco que dice quién lo mandó; al tocarla se puede guardar', () => {
    vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new TypeError())));
    pintar(mensaje({ type: 'sticker', sticker: { id: 'x' } }));
    const img = el().querySelector<HTMLImageElement>('img.sticker')!;
    expect(img.getAttribute('src')).toBe(URL_BASE);
    expect(img.alt).toBe('Sticker enviado por la persona');
    el().querySelector<HTMLButtonElement>('button.tocar')!.click();
    f.detectChanges();
    expect(el().querySelector('[role="dialog"]')?.getAttribute('aria-label')).toBe('Sticker');
    expect(el().querySelector('app-guardar-sticker button')?.textContent).toContain('Guardar sticker');

    pintar(mensaje({ type: 'media', kind: 'sticker', archivo_id: 'a1', archivo: { nombre: 'sticker.webp', tipo: 'image/webp', bytes: 10, ancho: 512, alto: 512, segundos: null } }, 'SALIENTE'));
    expect(el().querySelector<HTMLImageElement>('img.sticker')!.alt).toBe('Sticker enviado por el equipo');
  });

  it('video: en el chat, su primera imagen y solo los metadatos; al tocarlo se ve grande, con controles', () => {
    pintar(mensaje({ type: 'video', video: { id: 'x' } }));
    const v = el().querySelector<HTMLVideoElement>('video')!;
    expect(v.getAttribute('src')).toBe(URL_BASE + '#t=0.001');
    expect(v.controls).toBe(false);
    expect(v.getAttribute('preload')).toBe('metadata');
    el().querySelector<HTMLButtonElement>('button.video')!.click();
    f.detectChanges();
    const grande = el().querySelector<HTMLVideoElement>('[role="dialog"] video')!;
    expect(grande.getAttribute('src')).toBe(URL_BASE);
    expect(grande.controls).toBe(true);
    el().querySelector<HTMLButtonElement>('button.cerrar')!.click();
    f.detectChanges();
    expect(el().querySelector('[role="dialog"]')).toBeNull();
  });

  it('dice a la burbuja que la foto y el video van sin marco, y deja de decirlo si no cargan', async () => {
    pintar(mensaje({ type: 'image', image: { id: 'x' } }));
    expect(el().classList).toContain('a-la-vista');
    await fallar(404);
    expect(el().classList).not.toContain('a-la-vista');
    pintar(mensaje({ type: 'sticker', sticker: { id: 'x' } }));
    expect(el().classList).toContain('suelto');
    pintar(mensaje({ type: 'document', document: { id: 'x' } }));
    expect(el().className).not.toMatch(/a-la-vista|suelto/);
  });

  it('audio: una nota de voz que solo pide los metadatos', () => {
    pintar(mensaje({ type: 'audio', audio: { id: 'x' } }));
    const a = el().querySelector<HTMLAudioElement>('audio')!;
    expect(a.getAttribute('src')).toBe(URL_BASE);
    expect(a.getAttribute('preload')).toBe('metadata');
    expect(el().querySelector('button')?.getAttribute('aria-label')).toBe('Escuchar la nota de voz');
  });

  it('documento: enlace de descarga con el nombre del archivo', () => {
    pintar(mensaje({ type: 'document', document: { id: 'x', filename: 'temario.pdf' } }));
    const a = el().querySelector<HTMLAnchorElement>('a.documento')!;
    expect(a.getAttribute('href')).toBe(URL_BASE);
    expect(a.getAttribute('download')).toBe('temario.pdf');
    expect(a.textContent).toContain('temario.pdf');
    expect(a.textContent).toContain('PDF · Descargar');
  });

  it('un documento que todavía sube dice «Subiendo…» y no ofrece descargarlo', () => {
    const contenido = { type: 'media', kind: 'document', archivo_id: 'a1', archivo: { nombre: 'temario.pdf', tipo: 'application/pdf', bytes: 1_468_006 } };
    pintar({ ...mensaje({ ...contenido, subiendo: true }), direction: 'SALIENTE' });
    const a = () => el().querySelector<HTMLAnchorElement>('a.documento')!;
    expect(a().textContent).toContain('PDF · 1.4 MB · Subiendo…');
    expect(a().hasAttribute('href')).toBe(false);
    pintar({ ...mensaje(contenido), direction: 'SALIENTE' });
    expect(a().textContent).toContain('PDF · 1.4 MB · Descargar');
    expect(a().hasAttribute('href')).toBe(true);
  });

  it('si Meta ya no lo tiene (404 o 410) dice «Ya no está disponible», sin ofrecer reintentar', async () => {
    for (const estado of [404, 410]) {
      pintar(mensaje({ type: 'image', image: { id: 'x' } }));
      await fallar(estado);
      expect(el().textContent).toContain('Ya no está disponible');
      expect(el().querySelector('img, button')).toBeNull();
    }
  });

  it('un fallo pasajero dice «No se pudo cargar» y «Reintentar» lo vuelve a pedir', async () => {
    for (const estado of [500, 503, 'sin red'] as const) {
      pintar(mensaje({ type: 'image', image: { id: 'x' } }));
      await fallar(estado);
      expect(el().textContent).toContain('No se pudo cargar');
      expect(el().textContent).not.toContain('Ya no está disponible');
      el().querySelector<HTMLButtonElement>('button')!.click();
      f.detectChanges();
      expect(el().querySelector('img.miniatura')?.getAttribute('src')).toBe(URL_BASE);
    }
  });

  it('al volver internet se reintenta solo', async () => {
    pintar(mensaje({ type: 'image', image: { id: 'x' } }));
    await fallar('sin red');
    window.dispatchEvent(new Event('online'));
    f.detectChanges();
    expect(el().querySelector('img.miniatura')).not.toBeNull();
  });

  describe('lo que se mandó desde el CRM (spec 053)', () => {
    const URL_PROPIA = '/api/bandeja/conversaciones/c1/mensajes/a1/medio?archivo=true';
    const propio = (kind: string, tipo: string, extra: Record<string, unknown> = {}) =>
      mensaje({ type: 'media', kind, archivo_id: 'a1', archivo: { nombre: 'Temario.pdf', tipo, bytes: 1_300_000, ancho: 40, alto: 30, segundos: 8 }, ...extra }, 'SALIENTE');

    it('se ve por su chat y su identificador, igual que lo recibido', () => {
      pintar(propio('image', 'image/jpeg'));
      expect(el().querySelector('img.miniatura')?.getAttribute('src')).toBe(URL_PROPIA);
      pintar(propio('video', 'video/mp4'));
      expect(el().querySelector('video')?.getAttribute('src')).toBe(URL_PROPIA + '#t=0.001');
      expect(el().querySelector('.dura')?.textContent).toBe('0:08');
      pintar(propio('audio', 'audio/ogg', { voice: true }));
      expect(el().querySelector('audio')?.getAttribute('src')).toBe(URL_PROPIA);
      pintar(propio('document', 'application/pdf', { filename: 'Temario.pdf' }));
      expect(el().querySelector('a')?.getAttribute('href')).toBe(URL_PROPIA);
      expect(el().textContent).toContain('Temario.pdf');
      expect(el().textContent).toContain('1.2 MB');
    });
  });

  it('un mensaje saliente no pinta archivo', () => {
    pintar(mensaje({ type: 'image', image: { id: 'x' } }, 'SALIENTE'));
    expect(el().querySelector('img, video, audio, a')).toBeNull();
  });
});
