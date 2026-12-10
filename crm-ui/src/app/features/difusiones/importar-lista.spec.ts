import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { InformeLista } from '../../core/difusiones/difusiones-api';
import { ImportarLista, errorDeArchivoLista } from './importar-lista';

const MARCAS = [
  { id: 'm1', nombre: 'Escuela', slug: 'e', iniciales: 'E', color: '#000', archivada: false, cuentas: 1 },
  { id: 'm2', nombre: 'Vieja', slug: 'v', iniciales: 'V', color: '#000', archivada: true, cuentas: 0 },
];
const INFORME: InformeLista = {
  simulacion: true, listaId: null, filas: 6, aceptaron: 3, noAceptaron: 1, duplicados: 1, invalidos: 1, conBaja: 0,
  detalle: [
    { fila: 2, resultado: 'ACEPTO' },
    { fila: 3, resultado: 'NO_ACEPTO', motivo: 'No marcó que sí' },
    { fila: 4, resultado: 'DUPLICADO', motivo: 'Repetido en la fila 2' },
    { fila: 5, resultado: 'INVALIDO', motivo: 'Teléfono inválido' },
  ],
};

describe('errorDeArchivoLista', () => {
  it('acepta .xlsx y .csv y rechaza lo demás', () => {
    expect(errorDeArchivoLista({ name: 'a.xlsx', size: 10 })).toBeNull();
    expect(errorDeArchivoLista({ name: 'a.CSV', size: 10 })).toBeNull();
    expect(errorDeArchivoLista({ name: 'a.xls', size: 10 })).toMatch(/xlsx/);
    expect(errorDeArchivoLista({ name: 'a.pdf', size: 10 })).toMatch(/Excel o CSV/);
  });
});

describe('ImportarLista', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<ImportarLista>;
  let raiz: HTMLElement;
  const q = (id: string) => raiz.querySelector<HTMLElement>('#' + id);
  const repintar = async () => { await f.whenStable(); f.detectChanges(); };

  async function abrir() {
    f = TestBed.createComponent(ImportarLista);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    await repintar();
  }
  function escribirNombre(v: string) {
    const i = q('lista-nombre') as HTMLInputElement;
    i.value = v;
    i.dispatchEvent(new Event('input'));
  }
  function elegirArchivo(nombre = 'lista.xlsx') {
    const i = q('lista-archivo') as HTMLInputElement;
    Object.defineProperty(i, 'files', { value: [new File(['x'], nombre)], configurable: true });
    i.dispatchEvent(new Event('change'));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => { f?.destroy(); http.verify(); });

  it('ofrece solo las marcas activas y deja «Revisar» apagado hasta tener nombre y archivo', async () => {
    await abrir();
    const opciones = Array.from(raiz.querySelectorAll('#lista-marca option')).map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['Escuela']);
    expect((q('lista-revisar') as HTMLButtonElement).disabled).toBe(true);
  });

  it('revisa el archivo simulando y muestra el informe con las filas con problema', async () => {
    await abrir();
    escribirNombre('Asistentes 2026');
    elegirArchivo();
    await repintar();
    (q('lista-revisar') as HTMLButtonElement).click();
    const r = http.expectOne((x) => x.url === '/api/admin/difusiones/listas' && x.method === 'POST');
    expect(r.request.params.get('simular')).toBe('true');
    expect(r.request.params.get('marcaId')).toBe('m1');
    expect(r.request.params.get('nombre')).toBe('Asistentes 2026');
    r.flush(INFORME);
    await repintar();
    expect(q('informe-aceptaron')?.textContent).toContain('3');
    expect(q('informe')?.textContent).toContain('Todavía no se guardó nada');
    expect(raiz.querySelector('[data-fila="5"]')?.textContent).toContain('Teléfono inválido');
    expect(raiz.querySelector('[data-fila="2"]')).toBeNull();
    expect((q('lista-guardar') as HTMLButtonElement).disabled).toBe(false);
  });

  it('«Guardar lista» llama con simular=false y confirma', async () => {
    await abrir();
    escribirNombre('L');
    elegirArchivo('l.csv');
    await repintar();
    (q('lista-revisar') as HTMLButtonElement).click();
    http.expectOne((x) => x.method === 'POST').flush(INFORME);
    await repintar();
    (q('lista-guardar') as HTMLButtonElement).click();
    const r = http.expectOne((x) => x.method === 'POST');
    expect(r.request.params.get('simular')).toBe('false');
    r.flush({ ...INFORME, simulacion: false, listaId: 'l9' });
    await repintar();
    expect(q('lista-guardada')?.textContent).toContain('Lista guardada');
    expect(q('lista-guardar')).toBeNull();
  });

  it('sin nadie que aceptó, no deja guardar y lo dice', async () => {
    await abrir();
    escribirNombre('L');
    elegirArchivo();
    await repintar();
    (q('lista-revisar') as HTMLButtonElement).click();
    http.expectOne((x) => x.method === 'POST').flush({ ...INFORME, aceptaron: 0 });
    await repintar();
    expect((q('lista-guardar') as HTMLButtonElement).disabled).toBe(true);
    expect(q('informe')?.textContent).toContain('Nadie aceptó');
  });

  it('muestra el mensaje del CRM si falla', async () => {
    await abrir();
    escribirNombre('L');
    elegirArchivo();
    await repintar();
    (q('lista-revisar') as HTMLButtonElement).click();
    http.expectOne((x) => x.method === 'POST').flush({ code: 'x', message: 'No encontré la columna de teléfono' }, { status: 422, statusText: 'x' });
    await repintar();
    expect(q('lista-error')?.textContent).toContain('No encontré la columna de teléfono');
  });

  it('cambiar el archivo borra el informe anterior', async () => {
    await abrir();
    escribirNombre('L');
    elegirArchivo();
    await repintar();
    (q('lista-revisar') as HTMLButtonElement).click();
    http.expectOne((x) => x.method === 'POST').flush(INFORME);
    await repintar();
    elegirArchivo('otra.csv');
    await repintar();
    expect(q('informe')).toBeNull();
  });
});
