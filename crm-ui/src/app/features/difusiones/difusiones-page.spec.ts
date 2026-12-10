import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { DifusionesPage } from './difusiones-page';

const MARCAS = [
  { id: 'm1', nombre: 'Escuela', slug: 'e', iniciales: 'E', color: '#000', archivada: false, cuentas: 1 },
  { id: 'm2', nombre: 'Consulting', slug: 'c', iniciales: 'C', color: '#000', archivada: false, cuentas: 1 },
];
const FILA = { id: 'd1', plantilla: 'promo', creadoEn: '2026-12-01T15:00:00Z', estado: 'ENVIANDO', publico: 40, enviados: 20, noEnviados: 1, enEspera: 19, respondieron: 3 };

describe('DifusionesPage', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<DifusionesPage>;
  let raiz: HTMLElement;
  const q = (s: string) => raiz.querySelector<HTMLElement>(s);
  const repintar = async () => { await f.whenStable(); f.detectChanges(); };

  async function abrir(filas: object[] = [FILA]) {
    f = TestBed.createComponent(DifusionesPage);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    await repintar();
    http.expectOne((r) => r.url === '/api/admin/difusiones' && r.params.get('marcaId') === 'm1').flush(filas);
    await repintar();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => { f?.destroy(); http.verify(); });

  it('lista las difusiones de la marca con su estado y enlaza al resultado', async () => {
    await abrir();
    const fila = q('[data-difusion="d1"]')!;
    expect(fila.textContent).toContain('promo');
    expect(fila.textContent).toContain('Enviando');
    expect(fila.textContent).toContain('20 de 40');
    expect(fila.getAttribute('href')).toBe('/difusiones/d1');
  });

  it('el estado EN_CURSO del CRM se lee «En curso»', async () => {
    await abrir([{ ...FILA, estado: 'EN_CURSO' }]);
    expect(q('[data-difusion="d1"]')?.textContent).toContain('En curso');
  });

  it('tiene los botones «Nueva difusión» e «Importar lista»', async () => {
    await abrir();
    expect(q('#difusion-nueva')?.getAttribute('href')).toBe('/difusiones/nueva');
    expect(q('#difusion-importar')?.getAttribute('href')).toBe('/difusiones/importar');
  });

  it('sin difusiones muestra un estado vacío', async () => {
    await abrir([]);
    expect(raiz.textContent).toContain('Todavía no hay difusiones');
  });

  it('al cambiar de marca vuelve a pedir la lista', async () => {
    await abrir();
    const s = q('#difusiones-marca') as HTMLSelectElement;
    s.value = 'm2';
    s.dispatchEvent(new Event('change'));
    http.expectOne((r) => r.url === '/api/admin/difusiones' && r.params.get('marcaId') === 'm2').flush([]);
  });

  it('si falla muestra el mensaje y deja reintentar', async () => {
    f = TestBed.createComponent(DifusionesPage);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    await repintar();
    http.expectOne((r) => r.url === '/api/admin/difusiones').flush({ message: 'No tienes permiso' }, { status: 403, statusText: 'x' });
    await repintar();
    expect(q('#difusiones-error')?.textContent).toContain('No tienes permiso');
    (q('#difusiones-reintentar') as HTMLButtonElement).click();
    http.expectOne((r) => r.url === '/api/admin/difusiones').flush([]);
  });
});
