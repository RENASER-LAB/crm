import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { CuentasMetaPage } from './cuentas-meta-page';

const MARCAS = [
  { id: 'm1', nombre: 'Paraíso Renaser', slug: 'paraiso-renaser', iniciales: 'PR', color: '#0f766e', archivada: false, cuentas: 0 },
  { id: 'm2', nombre: 'Marca vieja', slug: 'marca-vieja', iniciales: 'MV', color: '#111111', archivada: true, cuentas: 0 },
];

function cuenta(extra: Record<string, unknown> = {}) {
  return {
    tipo: 'facebook', id: 'c1', nombre: 'Paraíso Renaser', marcaId: null, marcaNombre: null, sinAsignar: true, estado: 'PAUSADA',
    compartida: false, dueno: null, ...extra,
  };
}

function vista(cuentas: unknown[], extra: Record<string, unknown> = {}) {
  return {
    sincronizacionHabilitada: true, whatsappDisponible: true, cuentas, ultimaSincronizacion: null, permisosFaltantes: [], ...extra,
  };
}

describe('CuentasMetaPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.match(() => true));

  async function pintar(datos: object): Promise<ComponentFixture<CuentasMetaPage>> {
    const f = TestBed.createComponent(CuentasMetaPage);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/cuentas-meta').flush(datos);
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  const el = (f: ComponentFixture<CuentasMetaPage>) => f.nativeElement as HTMLElement;

  it('pinta tipo, nombre, marca, estado y compartida, y ofrece solo las marcas activas', async () => {
    const f = await pintar(
      vista([
        cuenta(),
        cuenta({ id: 'c2', tipo: 'instagram', nombre: 'Kelin', usuario: 'kelin', compartida: true, dueno: 'Kelin Merma Holding' }),
        cuenta({ id: 'c3', tipo: 'anuncios', nombre: 'Anuncios', estado: 'SIN_ACCESO', marcaId: 'm1', marcaNombre: 'Paraíso Renaser', sinAsignar: false }),
      ]),
    );
    const filas = el(f).querySelectorAll('tbody tr');
    expect(filas.length).toBe(3);
    expect(filas[0].textContent).toContain('Página de Facebook');
    expect(filas[1].textContent).toContain('Sí, de Kelin Merma Holding');
    expect(filas[2].textContent).toContain('Sin acceso');
    expect(filas[2].querySelector('.estado')?.getAttribute('data-problema')).toBe('true');
    const opciones = [...filas[0].querySelectorAll('option')].map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['Sin asignar', 'Paraíso Renaser']);
    expect(el(f).querySelector('select[aria-label="Marca de Anuncios"]')).not.toBeNull();
  });

  it('al elegir una marca la asigna por la ruta de su tipo y vuelve a leer', async () => {
    const f = await pintar(vista([cuenta()]));
    const select = el(f).querySelector<HTMLSelectElement>('select')!;
    select.value = 'm1';
    select.dispatchEvent(new Event('change'));
    const r = http.expectOne('/api/admin/cuentas-meta/facebook/c1/marca');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ marcaId: 'm1' });
    r.flush(null, { status: 204, statusText: 'No Content' });
    await new Promise((r) => setTimeout(r));
    TestBed.tick();
    http.expectOne('/api/admin/cuentas-meta').flush(vista([cuenta({ marcaId: 'm1', marcaNombre: 'Paraíso Renaser', sinAsignar: false })]));
    http.expectOne('/api/admin/marcas').flush(MARCAS);
  });

  it('«Sincronizar ahora» dice qué permiso falta y que la carga a mano sigue', async () => {
    const f = await pintar(vista([cuenta()]));
    const boton = [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === 'Sincronizar ahora')!;
    boton.click();
    const r = http.expectOne('/api/admin/cuentas-meta/sincronizar');
    expect(r.request.method).toBe('POST');
    r.flush({
      en: '2026-11-09T15:00:00Z', nuevas: 3, porReconectar: 0, bordes: [], permisosFaltantes: ['ads_read'],
      numerosSinConectar: [], botDisponible: true,
    });
    await new Promise((r) => setTimeout(r));
    TestBed.tick();
    http.expectOne('/api/admin/cuentas-meta').flush(vista([cuenta()]));
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    await f.whenStable();
    f.detectChanges();
    const aviso = el(f).querySelector('[data-permisos]')?.textContent ?? '';
    expect(aviso).toContain('ads_read');
    expect(aviso).toContain('a mano desde Redes');
    expect(el(f).querySelector('[data-resultado]')?.textContent).toContain('3 nuevas');
  });

  it('con la carga apagada deshabilita «Sincronizar ahora» y lo explica', async () => {
    const f = await pintar(vista([], { sincronizacionHabilitada: false }));
    const boton = [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === 'Sincronizar ahora')!;
    expect(boton.disabled).toBe(true);
    expect(el(f).querySelector('[data-apagada]')).not.toBeNull();
  });

  it('muestra el aviso de espera cuando Meta puso límite', async () => {
    const f = await pintar(
      vista([cuenta()], {
        ultimaSincronizacion: {
          en: '2026-11-09T15:00:00Z', nuevas: 0, porReconectar: 0, permisosFaltantes: [], numerosSinConectar: [], botDisponible: true,
          bordes: [{ borde: 'PAGINAS_PROPIAS', ruta: 'owned_pages', estado: 'LIMITE', esperaHasta: '2026-11-09T15:15:00Z', encontrados: 0 }],
        },
      }),
    );
    expect(el(f).querySelector('[data-espera]')?.textContent).toContain('owned_pages');
  });
});
