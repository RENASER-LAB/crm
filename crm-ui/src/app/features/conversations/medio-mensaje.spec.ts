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

  it('sticker: imagen sin botón ni marco', () => {
    pintar(mensaje({ type: 'sticker', sticker: { id: 'x' } }));
    expect(el().querySelector('img.sticker')?.getAttribute('src')).toBe(URL_BASE);
    expect(el().querySelector('button')).toBeNull();
  });

  it('video: controles y solo los metadatos', () => {
    pintar(mensaje({ type: 'video', video: { id: 'x' } }));
    const v = el().querySelector<HTMLVideoElement>('video')!;
    expect(v.getAttribute('src')).toBe(URL_BASE);
    expect(v.controls).toBe(true);
    expect(v.getAttribute('preload')).toBe('metadata');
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

  it('un mensaje saliente no pinta archivo', () => {
    pintar(mensaje({ type: 'image', image: { id: 'x' } }, 'SALIENTE'));
    expect(el().querySelector('img, video, audio, a')).toBeNull();
  });
});
