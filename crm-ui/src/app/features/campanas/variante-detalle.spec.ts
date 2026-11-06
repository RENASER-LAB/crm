import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { campanaDePrueba, varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { VarianteDetallePage } from './variante-detalle';

describe('VarianteDetallePage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: 'v1' })) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  async function pintar(variante = varianteDePrueba()) {
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(variante);
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    await f.whenStable();
    http.expectOne('/api/admin/eventos').flush([]);
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await f.whenStable();
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1/versiones/1/vista-previa').flush('<html><body></body></html>');
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  /** Subir lee el archivo antes de mandarlo (por si es la página final del CRM): la petición sale un poco después. */
  async function subida(): Promise<TestRequest> {
    let peticion: TestRequest | undefined;
    await vi.waitFor(() => {
      [peticion] = http.match({ method: 'POST', url: '/api/admin/variantes/v1/versiones' });
      if (!peticion) throw new Error('Todavía no se subió nada');
    });
    return peticion!;
  }

  /** Responde la subida, la recarga del detalle y la vista previa de la v2, y espera el aviso. */
  async function terminarSubida(f: { detectChanges(): void }, el: HTMLElement, peticion: TestRequest, aviso: string) {
    peticion.flush(varianteDePrueba(), { status: 201, statusText: 'Created' });
    await vi.waitFor(() => {
      const [detalle] = http.match('/api/admin/variantes/v1');
      if (!detalle) throw new Error('Todavía no se recargó');
      detalle.flush(varianteDePrueba({ versionVigente: 2 }));
    });
    await vi.waitFor(() => {
      f.detectChanges();
      http.match('/api/admin/variantes/v1/versiones/2/vista-previa').forEach((r) => r.flush('<html></html>'));
      expect(el.textContent).toContain(aviso);
    });
  }

  const boton = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(texto))!;

  it('reúne subir, vista previa, revisión, aprobar, enlace de WhatsApp y versiones', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Hero negro');
    expect(texto).toContain('Lista para aprobar');
    expect(texto).toContain('Subir una versión nueva');
    expect(el.querySelectorAll('iframe').length).toBeGreaterThan(0);
    expect(el.querySelector('app-hallazgos')).not.toBeNull();
    expect(el.querySelector('app-aprobar')).not.toBeNull();
    expect(el.querySelector('.sufijo')?.textContent).toBe('+ código del anuncio');
    expect(texto).toContain('879 kB');
    // Fechas, lugar y entrada son datos fijos de la campaña: se ven, pero se cambian en la campaña (FR-021).
    expect(el.querySelector('.datos-fijos')?.textContent).toContain('Hotel Libertador · Calle Bolívar 105 · Gratis');
    expect(el.querySelector('.datos-fijos a')?.textContent).toContain('Se cambian en la campaña');
  });

  it('la página final se copia al final: en el Paso 4, después de aprobar y de la medición', async () => {
    const { el } = await pintar(varianteDePrueba({ versionAprobada: 1 }));
    const final = el.querySelector('#paso-compartir app-pagina-final');
    expect(final).not.toBeNull();
    expect(el.querySelector('#paso-compartir .paso-num')?.textContent).toContain('Paso 4 · Compartir y copiar la página final');
    expect(el.querySelector('#paso-aprobar')?.textContent).not.toContain('Copiar la página final');
    expect(el.querySelector('#paso-aprobar .paso-num')?.textContent?.trim()).toBe('Paso 3');
    // En la pantalla va después del Paso 3 y de la medición (y de todo lo demás del Paso 4).
    const despues = (a: Element, b: Element) => !!(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
    expect(despues(el.querySelector('#paso-aprobar')!, final!)).toBe(true);
    expect(despues(el.querySelector('#paso-compartir app-enlace-whatsapp')!, final!)).toBe(true);
  });

  it('un sitio del generador no tiene página final: se publica al aprobar', async () => {
    const sitio = { numero: 1, bytes: 40_000, sha256: 'b'.repeat(64), subidoPor: 'generador', subidoEn: '2026-10-13T15:00:00Z', sitio: true, url: '/l/7k2m9qxa/v1/?rn_vista=1' };
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba({ versiones: [sitio], versionAprobada: 1, opciones: [], mapeo: [] }));
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    await f.whenStable();
    http.expectOne('/api/admin/eventos').flush([]);
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await f.whenStable();
    f.detectChanges();
    http.match('/api/admin/variantes/v1/versiones/1/vista-previa').forEach((r) => r.flush('<html></html>'));
    await f.whenStable();
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('app-pagina-final')).toBeNull();
    expect(el.querySelector('#paso-compartir .paso-num')?.textContent?.trim()).toBe('Paso 4 · Compartir');
    expect(el.querySelector('#paso-aprobar')?.textContent).toContain('Publicada');
  });

  it('rechaza antes de subir un archivo que no es HTML', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [new File(['%PDF'], 'landing.pdf')], configurable: true });
    input.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el.textContent).toContain('no es una página web');
  });

  it('sube el HTML y avisa si era el mismo que el vigente', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [new File(['<html></html>'], 'landing.html')], configurable: true });
    input.dispatchEvent(new Event('change'));
    (await subida()).flush(varianteDePrueba({ sinCambios: true }), { status: 200, statusText: 'OK' });
    await vi.waitFor(() => {
      const [detalle] = http.match('/api/admin/variantes/v1');
      if (!detalle) throw new Error('Todavía no se recargó');
      detalle.flush(varianteDePrueba());
    });
    await vi.waitFor(() => {
      f.detectChanges();
      expect(el.textContent).toContain('Esa página ya es la vigente');
    });
  });

  it('sube el código pegado del bloque de Systeme.io como si fuera un archivo', async () => {
    const { f, el } = await pintar();
    boton(el, 'Pega el código').click();
    f.detectChanges();
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    expect(boton(el, 'Subir el código').disabled).toBe(true);

    const codigo = '<style>#renaser-week{color:#fff}</style>\n<div id="renaser-week"><form id="rwForm"></form></div>';
    area.value = codigo;
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();

    const peticion = await subida();
    const archivo = (peticion.request.body as FormData).get('archivo') as File;
    expect(archivo.name).toBe('7k2m9qxa-pegado.html');
    expect(await archivo.text()).toBe(codigo);
    await terminarSubida(f, el, peticion, 'Subida la v2');
    // Subido, la caja se cierra y queda el enlace para pegar otra versión.
    expect(el.querySelector('.pegar')).toBeNull();
  });

  it('no sube un texto que no es código de una página', async () => {
    const { f, el } = await pintar();
    boton(el, 'Pega el código').click();
    f.detectChanges();
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    area.value = 'Hola, te paso la landing';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();
    f.detectChanges();
    expect(el.textContent).toContain('no parece el código de una página');
    expect(http.match({ method: 'POST', url: '/api/admin/variantes/v1/versiones' })).toEqual([]);
  });

  it('la página final del CRM pegada de vuelta se sube sin el registro ni la medición del CRM', async () => {
    const { f, el } = await pintar();
    boton(el, 'Pega el código').click();
    f.detectChanges();
    const diseno = '<div id="renaser-week"><form id="rwForm"></form></div>\n';
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    area.value =
      diseno +
      '<script src="https://crm.renaser.pe/l/K7Q2/medicion.js?v=1" async></script>\n' +
      '<style>.renaser-consentimiento{display:flex}</style>\n' +
      '<script>var RenaserRegistro=(()=>({iniciarRegistro(){}}))();\nRenaserRegistro.iniciarRegistro({});</script>\n';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();

    const peticion = await subida();
    expect(await ((peticion.request.body as FormData).get('archivo') as File).text()).toBe(diseno);
    await terminarSubida(f, el, peticion, 'Traía el registro y la medición del CRM: se quitaron');
  });
});
