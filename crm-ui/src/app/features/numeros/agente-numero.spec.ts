import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Numero } from '../../core/numeros/numeros-api';
import { AgenteNumero } from './agente-numero';

const NUMERO: Numero = {
  id: 'n1', nombre: 'Ventas', numeroVisible: '51999111222', proposito: 'VENTAS', bienvenida: null, guia: null, estado: 'ACTIVO',
  principal: false, coexistencia: false, ultimoAviso: null, revision: 4,
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('AgenteNumero (spec 041, U-04)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function pintar(n: Partial<Numero> = {}): { f: ComponentFixture<AgenteNumero>; emitidos: number[] } {
    const f = TestBed.createComponent(AgenteNumero);
    f.componentRef.setInput('numero', { ...NUMERO, ...n });
    const emitidos: number[] = [];
    f.componentInstance.cambiado.subscribe(() => emitidos.push(1));
    f.detectChanges();
    return { f, emitidos };
  }
  const el = (f: ComponentFixture<AgenteNumero>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<AgenteNumero>, texto: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
  function escribir(f: ComponentFixture<AgenteNumero>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('muestra los cuatro estados', () => {
    expect(el(pintar().f).textContent).toContain('Apagado');
    expect(el(pintar({ agenteIa: true }).f).textContent).toContain('Encendido');
    expect(el(pintar({ agenteIa: true, agenteEstado: 'SIN_INSTRUCCIONES' }).f).textContent).toContain('Encendido, sin instrucciones');
    expect(el(pintar({ agenteIa: true, agenteEstado: 'RESPALDO', agenteMotivoRespaldo: 'limite_plan' }).f).textContent).toContain('En respaldo (se acabó el cupo del plan)');
  });

  it('encender pide confirmación, explica qué cambia y recién entonces envía el cambio', async () => {
    const { f, emitidos } = pintar();
    boton(f, 'Encender').click();
    f.detectChanges();
    expect(el(f).textContent).toContain('contesta solo');
    http.expectNone('/api/admin/numeros-whatsapp/n1');
    boton(f, 'Sí, encender').click();
    const r = http.expectOne({ method: 'PATCH', url: '/api/admin/numeros-whatsapp/n1' });
    expect(r.request.headers.get('If-Match')).toBe('4');
    expect(r.request.body).toEqual({ agenteIa: true });
    r.flush({ ...NUMERO, agenteIa: true });
    await asentar(f);
    expect(emitidos.length).toBe(1);
  });

  it('apagar no pide confirmación', () => {
    const { f } = pintar({ agenteIa: true });
    boton(f, 'Apagar').click();
    expect(http.expectOne({ method: 'PATCH', url: '/api/admin/numeros-whatsapp/n1' }).request.body).toEqual({ agenteIa: false });
  });

  it('sin el permiso el interruptor está deshabilitado y se explica por qué', () => {
    const { f } = pintar({ agentePuedeEncender: false });
    expect(boton(f, 'Encender').disabled).toBe(true);
    expect(el(f).textContent).toContain('permiso');
  });

  it('valida espera 3–15 y tope 1–100 y envía solo lo que cambió', async () => {
    const { f } = pintar();
    boton(f, 'Ajustes').click();
    f.detectChanges();
    escribir(f, 'espera', '2');
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('3 a 15');
    expect(boton(f, 'Guardar ajustes').disabled).toBe(true);
    escribir(f, 'espera', '10');
    escribir(f, 'tope', '101');
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('1 a 100');
    escribir(f, 'tope', '30');
    boton(f, 'Guardar ajustes').click();
    const r = http.expectOne({ method: 'PATCH', url: '/api/admin/numeros-whatsapp/n1' });
    expect(r.request.body).toEqual({ agenteEsperaS: 10, agenteTopeDia: 30 });
    r.flush(NUMERO);
    await asentar(f);
  });

  it('el 403 se dice en llano', async () => {
    const { f } = pintar({ agenteIa: true });
    boton(f, 'Apagar').click();
    http.expectOne({ method: 'PATCH', url: '/api/admin/numeros-whatsapp/n1' }).flush({}, { status: 403, statusText: 'Forbidden' });
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('permiso');
  });
});
