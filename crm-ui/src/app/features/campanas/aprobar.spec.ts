import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { VarianteDetalle } from '../../core/campanas/campanas-api';
import { varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { Aprobar } from './aprobar';

describe('Aprobar', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    // La descarga crea un enlace temporal; jsdom no implementa createObjectURL.
    URL.createObjectURL = vi.fn(() => 'blob:x');
    URL.revokeObjectURL = vi.fn();
  });

  afterEach(() => http.verify());

  function pintar(v: VarianteDetalle, diaCampana: string | null = 'd16') {
    const f = TestBed.createComponent(Aprobar);
    f.componentRef.setInput('variante', v);
    f.componentRef.setInput('diaCampana', diaCampana);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  const botonAprobar = (el: HTMLElement) =>
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Aprobar'));

  it('solo ofrece las fechas de su campaña (FR-012) y lo dice', () => {
    const { el } = pintar(varianteDePrueba({ diasEvento: [{ id: 'd16', fecha: '2026-09-16', inicio: '19:00' }] }));
    const opciones = [...el.querySelectorAll('select option')].map((o) => o.getAttribute('value')).filter(Boolean);
    expect(new Set(opciones)).toEqual(new Set(['d16']));
    expect(el.textContent).toContain('Solo se ofrecen las fechas de esta campaña');
    expect(el.textContent).not.toContain('Otro día');
  });

  it('con un bloqueante abierto el botón queda deshabilitado y dice por qué, en llano', () => {
    const { el } = pintar(
      varianteDePrueba({
        revision: { estado: 'CON_HALLAZGOS', version: 1, motor: 'DETERMINISTA', error: null, hallazgos: [
          { id: 'h1', tipo: 'DIA_SEMANA_INCORRECTO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA', fragmento: 'Jueves 18',
            esperado: 'viernes', sugerencia: 'Viernes 18', estado: 'ABIERTO', motivoDescarte: null },
        ] },
      }),
    );
    expect(botonAprobar(el)?.disabled).toBe(true);
    expect(el.textContent).toContain('Quedan incongruencias que bloquean');
  });

  it('sin IA pide «Revisé las fechas a mano» y lo manda al aprobar; no descarga nada: la página final va al final', async () => {
    const { f, el } = pintar(varianteDePrueba({ revision: { estado: 'NO_DISPONIBLE', version: 1, motor: 'DETERMINISTA', error: 'timeout', hallazgos: [] } }));
    expect(botonAprobar(el)?.disabled).toBe(true);

    const casilla = el.querySelector<HTMLInputElement>('.casilla input')!;
    casilla.checked = true;
    casilla.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(botonAprobar(el)?.disabled).toBe(false);

    botonAprobar(el)!.click();
    const req = http.expectOne('/api/admin/variantes/v1/aprobar');
    expect(req.request.body).toEqual({ confirmoRevisionManual: true });
    req.flush({ varianteId: 'v1', version: 1, endpointRegistro: 'https://crm.renaser.pe/api/intake',
      descarga: '/api/admin/variantes/v1/html-final', corsRecordatorio: 'Añade el dominio a CORS_ORIGENES' });
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Aprobada la v1. Revisa la medición y, al terminar, copia la página final en el Paso 4.');
    // Ninguna descarga: http.verify() del afterEach falla si se pidió la página final.
  });

  it('un sitio del generador se aprueba y se publica: no descarga nada y muestra su link', async () => {
    const sitio = { numero: 1, bytes: 40_000, sha256: 'b'.repeat(64), subidoPor: 'generador', subidoEn: '2026-10-13T15:00:00Z', sitio: true, url: '/l/7k2m9qxa/v1/?rn_vista=1' };
    const { f, el } = pintar(varianteDePrueba({ versiones: [sitio], opciones: [], mapeo: [] }));
    expect(botonAprobar(el)?.textContent).toContain('y publicar');
    botonAprobar(el)!.click();
    http.expectOne('/api/admin/variantes/v1/aprobar').flush({ varianteId: 'v1', version: 1, endpointRegistro: 'https://crm.renaser.pe/api/intake',
      descarga: null, corsRecordatorio: null, urlPublica: '/l/7k2m9qxa/' });
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Ya está publicada');
    // Ninguna descarga: http.verify() del afterEach falla si se pidió el html-final.
  });

  it('con un sitio aprobado se ve el link publicado en vez de la descarga', () => {
    const sitio = { numero: 1, bytes: 40_000, sha256: 'b'.repeat(64), subidoPor: 'generador', subidoEn: '2026-10-13T15:00:00Z', sitio: true, url: null };
    const { el } = pintar(varianteDePrueba({ versiones: [sitio], versionAprobada: 1, opciones: [], mapeo: [] }));
    expect(el.textContent).toContain('/l/7k2m9qxa/');
    expect(el.textContent).not.toContain('Descargar la página final');
  });

  it('los motivos de un 409 se ven en lenguaje llano', async () => {
    const { f, el } = pintar(varianteDePrueba());
    botonAprobar(el)!.click();
    http.expectOne('/api/admin/variantes/v1/aprobar').flush({ motivos: ['REVISION_DESACTUALIZADA'] }, { status: 409, statusText: 'Conflict' });
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Relanzar revisión');
    expect(botonAprobar(el)?.disabled).toBe(true);
  });

  it('aprobada una landing subida: no ofrece descargar ni copiar aquí, manda a la medición y al Paso 4', () => {
    const { el } = pintar(varianteDePrueba({ versionVigente: 3, versionAprobada: 2 }));
    expect(el.querySelector('h2')?.textContent).toBe('Aprobar la versión');
    expect(el.textContent).toContain('Aprobada la v2.');
    expect(el.textContent).toContain('La página final sigue siendo la v2 hasta que apruebes la v3');
    expect(el.textContent).toContain('copia la página final en el Paso 4');
    expect(el.textContent).not.toContain('Descargar');
    expect(el.textContent).not.toContain('Copiar la página final');
    expect(botonAprobar(el)?.textContent?.trim()).toBe('Aprobar v3');
  });

  it('un sitio aprobado muestra su registro vinculado', () => {
    const sitio = { numero: 1, bytes: 40_000, sha256: 'b'.repeat(64), subidoPor: 'generador', subidoEn: '2026-10-13T15:00:00Z', sitio: true, url: null };
    const { el } = pintar(varianteDePrueba({ versiones: [sitio], versionAprobada: 1, opciones: [], mapeo: [] }));
    expect(el.querySelector<HTMLInputElement>('input[readonly]')?.value).toBe('POST https://crm.renaser.pe/api/intake');
    expect(el.textContent).toContain('Registro vinculado');
  });

  it('el mapeo se confirma con el día elegido para cada opción', async () => {
    const { f, el } = pintar(
      varianteDePrueba({ mapeo: [{ etiqueta: 'Miércoles 16', diaEventoId: 'd16', confirmado: false, confianza: 1 }] }),
    );
    expect(el.textContent).toContain('Propuesto (100 %)');
    const select = el.querySelectorAll('select')[1] as HTMLSelectElement;
    select.value = 'd17';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Confirmar días'))!.click();
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/variantes/v1/mapeo' });
    expect(req.request.body.opciones).toEqual([
      { etiqueta: 'Miércoles 16', diaEventoId: 'd16', confirmado: true, confianza: 1 },
      { etiqueta: 'Jueves 17', diaEventoId: 'd17', confirmado: true, confianza: null },
    ]);
    req.flush(null);
    await f.whenStable();
  });
});
