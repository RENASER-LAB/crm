import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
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

  async function pintar() {
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba());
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
    http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/versiones' })
      .flush(varianteDePrueba({ sinCambios: true }), { status: 200, statusText: 'OK' });
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba());
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Esa página ya es la vigente');
  });
});
