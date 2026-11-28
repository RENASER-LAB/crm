import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MarcaDetalle } from './marca-detalle';

const MARCA = {
  id: 'm1', nombre: 'Paraíso Renaser', slug: 'paraiso-renaser', iniciales: 'PR', color: '#0f766e', archivada: false,
  archivadaEn: null, cuentas: 1, eventos: 2,
};

const EVENTO = {
  id: 'e1', slug: 'taller', nombre: 'Taller de pago', sede: null, publicado: true, primerDia: null, ultimoDia: null,
  dias: 0, registrados: 3, confirmados: 1, archivado: false, marcaId: 'm1', marcaNombre: 'Paraíso Renaser',
};

const CUENTAS = {
  sincronizacionHabilitada: true, whatsappDisponible: true, permisosFaltantes: [],
  cuentas: [
    { tipo: 'instagram', id: 'r1', nombre: 'Paraíso', usuario: 'paraisorenaser', marcaId: 'm1', sinAsignar: false, estado: 'ACTIVA', compartida: false },
    { tipo: 'instagram', id: 'r2', nombre: 'Escuela', usuario: 'escuelarenaser', marcaId: 'm2', sinAsignar: false, estado: 'ACTIVA', compartida: false },
  ],
};

const ATRIBUCION = {
  marcaId: 'm1', marca: 'Paraíso Renaser', totalRegistros: 5, sinCuenta: 1,
  porCuenta: [
    { cuentaId: 'r1', red: 'INSTAGRAM', usuario: 'paraisorenaser', marcaId: 'm1', marca: 'Paraíso Renaser', deOtraMarca: false, registros: 1 },
    { cuentaId: 'r2', red: 'INSTAGRAM', usuario: 'escuelarenaser', marcaId: 'm2', marca: 'Escuela Renaser', deOtraMarca: true, registros: 3 },
  ],
  porMarca: [
    { marcaId: 'm2', marca: 'Escuela Renaser', esLaOrganizadora: false, registros: 3 },
    { marcaId: 'm1', marca: 'Paraíso Renaser', esLaOrganizadora: true, registros: 1 },
  ],
};

describe('MarcaDetalle', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(cerebro: unknown[] = []): Promise<ComponentFixture<MarcaDetalle>> {
    const f = TestBed.createComponent(MarcaDetalle);
    f.componentRef.setInput('id', 'm1');
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/marcas/m1').flush(MARCA);
    http.expectOne('/api/admin/eventos?marcaId=m1').flush([EVENTO]);
    http.expectOne('/api/admin/cuentas-meta').flush(CUENTAS);
    http.expectOne('/api/admin/marcas/m1/atribucion').flush(ATRIBUCION);
    // Cerebro y la pestaña «Material» (spec 040) piden sus datos en los pases siguientes.
    const AJUSTES = { maxImagenMb: 5, maxAudioMb: 16, maxVideoMb: 16, maxPdfMb: 100, textoEnvio: null };
    for (let pase = 0; pase < 4; pase++) {
      await new Promise((r) => setTimeout(r));
      f.detectChanges();
      TestBed.tick();
      http.match({ method: 'GET', url: '/api/admin/conocimiento/faq?marcaId=m1' }).forEach((r) => r.flush(cerebro));
      http.match('/api/admin/marcas/m1/agente').forEach((r) => r.flush({ version: null, instrucciones: '', textos: {}, versiones: [] }));
      http.match('/api/admin/marcas/m1/coach').forEach((r) => r.flush({ califica: false, informe: false }));
      http.match('/api/admin/marcas/m1/escalamiento').forEach((r) => r.flush(null));
      http.match('/api/admin/marcas/m1/material?estado=ACTIVA').forEach((r) => r.flush({ items: [], total: 0 }));
      http.match('/api/admin/marcas/m1/biblioteca/ajustes').forEach((r) => r.flush(AJUSTES));
    }
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    return f;
  }

  const el = (f: ComponentFixture<MarcaDetalle>) => f.nativeElement as HTMLElement;

  it('muestra los eventos de la marca, sus cuentas y crea eventos dentro de ella', async () => {
    const f = await pintar();
    expect(el(f).querySelector('h1')?.textContent).toContain('Paraíso Renaser');
    expect(el(f).querySelector('[data-evento="Taller de pago"]')?.textContent).toContain('3 registrados');
    const nuevo = el(f).querySelector<HTMLAnchorElement>('#nuevo-evento-en-marca')!;
    expect(nuevo.getAttribute('href')).toBe('/eventos/nuevo?marca=m1');
    // Solo las cuentas de esta marca.
    const cuentas = el(f).querySelector('[aria-label="Cuentas de la marca"]')!;
    expect(cuentas.textContent).toContain('paraisorenaser');
    expect(cuentas.textContent).not.toContain('escuelarenaser');
  });

  it('trae las secciones Identidad y Cerebro, y el aviso «Sin cerebro» cuando no hay preguntas', async () => {
    const f = await pintar();
    expect(el(f).querySelector('#t-identidad')?.textContent).toContain('Identidad');
    expect(el(f).querySelector('#t-cerebro')?.textContent).toContain('Cerebro');
    expect(el(f).querySelector('#sin-cerebro')?.textContent).toContain('usa solo su guía');
  });

  it('el reporte separa las cuentas de otras marcas y suma por la marca que trajo a la gente', async () => {
    const f = await pintar();
    expect(el(f).querySelector('#total-registros')?.textContent).toContain('5');
    expect(el(f).querySelector('#total-registros')?.textContent).toContain('1 sin cuenta');
    const otra = el(f).querySelector('[data-cuenta="escuelarenaser"]')!;
    expect(otra.textContent).toContain('Escuela Renaser');
    expect(otra.textContent).toContain('otra marca');
    expect(otra.textContent).toContain('3');
    expect(el(f).querySelector('[data-cuenta="paraisorenaser"]')?.textContent).not.toContain('otra marca');
    expect(el(f).querySelector('[data-marca-trajo="Paraíso Renaser"]')?.textContent).toContain('la organizadora');
  });

  it('el filtro «Archivados» pide solo los archivados de la marca y el rango de fechas vuelve a calcular', async () => {
    const f = await pintar();
    [...el(f).querySelectorAll<HTMLButtonElement>('.filtro button')].find((b) => b.textContent?.trim() === 'Archivados')!.click();
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/eventos?archivados=true&marcaId=m1').flush([]);
    await f.whenStable();
    f.detectChanges();
    expect(el(f).textContent).toContain('No hay eventos archivados');

    const desde = el(f).querySelector<HTMLInputElement>('input[name="desde"]')!;
    desde.value = '2026-11-01';
    desde.dispatchEvent(new Event('input'));
    el(f).querySelector<HTMLButtonElement>('.rango button')!.click();
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/marcas/m1/atribucion?desde=2026-11-01').flush(ATRIBUCION);
    await f.whenStable();
  });
});
