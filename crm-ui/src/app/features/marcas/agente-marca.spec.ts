import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { AgenteMarca, vistaPrevia } from './agente-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca de prueba', slug: 'marca', iniciales: 'MP', color: '#0f766e', archivada: false, cuentas: 0 };
const URL = '/api/admin/marcas/m1/agente';
const VIGENTE = {
  version: 2, instrucciones: 'Sé cercano.', textos: { respaldo: 'Hola {nombre}' },
  versiones: [
    { version: 2, creadaPor: 'ricardo', creadaEn: '2026-11-25T10:00:00Z', restauradaDe: null },
    { version: 1, creadaPor: 'ricardo', creadaEn: '2026-11-24T10:00:00Z', restauradaDe: null },
  ],
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('AgenteMarca (spec 041, U-02)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(datos: object): Promise<ComponentFixture<AgenteMarca>> {
    const f = TestBed.createComponent(AgenteMarca);
    f.componentRef.setInput('marca', MARCA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL }).flush(datos);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<AgenteMarca>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<AgenteMarca>, texto: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(texto))!;
  function escribir(f: ComponentFixture<AgenteMarca>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('sin instrucciones avisa que el agente no atiende y muestra un ejemplo neutro', async () => {
    const f = await pintar({ version: null, instrucciones: '', textos: {}, versiones: [] });
    expect(el(f).querySelector('#sin-instrucciones')?.textContent).toContain('no atiende');
    const ta = el(f).querySelector<HTMLTextAreaElement>('[name="instrucciones"]')!;
    expect(ta.placeholder).toContain('Quiénes somos');
    expect(ta.placeholder).not.toContain('Marca de prueba');
  });

  it('cuenta los caracteres sobre 12 000 y guardar crea una versión con la versión base', async () => {
    const f = await pintar(VIGENTE);
    expect(el(f).querySelector('#sin-instrucciones')).toBeNull();
    expect(boton(f, 'Guardar').disabled).toBe(true);
    escribir(f, 'instrucciones', 'Sé cercano y breve.');
    expect(el(f).querySelector('.contador')?.textContent).toContain('19 / 12000');
    boton(f, 'Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: URL });
    expect(r.request.body).toMatchObject({ instrucciones: 'Sé cercano y breve.', versionBase: 2 });
    r.flush({ ...VIGENTE, version: 3, instrucciones: 'Sé cercano y breve.' });
    await asentar(f);
    expect(el(f).textContent).toContain('Guardado como versión nueva');
  });

  it('con 409 avisa del conflicto y recarga la vigente', async () => {
    const f = await pintar(VIGENTE);
    escribir(f, 'instrucciones', 'Otra cosa');
    boton(f, 'Guardar').click();
    http.expectOne({ method: 'PUT', url: URL }).flush({ code: 'version_desactualizada' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL }).flush({ ...VIGENTE, version: 3, instrucciones: 'De otra persona' });
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('Alguien guardó otra versión');
    expect(el(f).querySelector<HTMLTextAreaElement>('[name="instrucciones"]')!.value).toBe('De otra persona');
  });

  it('lista las versiones y volver a una pide confirmación', async () => {
    const f = await pintar(VIGENTE);
    expect(el(f).querySelector('[data-version="2"]')?.textContent).toContain('Vigente');
    boton(f, 'Volver a esta versión').click();
    f.detectChanges();
    expect(el(f).textContent).toContain('¿Volver a la versión 1?');
    http.expectNone(`${URL}/versiones/1/restaurar`);
    boton(f, 'Sí, volver').click();
    http.expectOne({ method: 'POST', url: `${URL}/versiones/1/restaurar` }).flush({ ...VIGENTE, version: 3, instrucciones: 'v1' });
    await asentar(f);
    expect(el(f).textContent).toContain('volvimos a la versión 1');
  });

  it('los textos muestran su vista previa con las variables puestas', async () => {
    const f = await pintar(VIGENTE);
    expect(el(f).querySelector('[data-previa="respaldo"]')?.textContent).toContain('Hola Ana');
    expect(vistaPrevia('{asistente} de {marca}', 'X')).toBe('el asistente de X');
  });
});
