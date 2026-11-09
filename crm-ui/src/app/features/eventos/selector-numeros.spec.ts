import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { SelectorNumeros } from './selector-numeros';

const LISTA = [
  { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
  { id: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100', principal: false, estado: 'PAUSADO' },
];

describe('SelectorNumeros · «Números que lo atienden» (spec 025, AC-08)', () => {
  let f: ComponentFixture<SelectorNumeros>;
  let http: HttpTestingController;
  const el = () => f.nativeElement as HTMLElement;
  const casillas = () => [...el().querySelectorAll<HTMLInputElement>('input[type=checkbox]')];
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(SelectorNumeros);
  });

  it('lista los números con su nombre, número y aviso si no están activos', async () => {
    f.detectChanges();
    http.expectOne('/api/admin/numeros-whatsapp').flush(LISTA);
    await paso();
    expect(casillas()).toHaveLength(2);
    expect(el().textContent).toContain('Renaser');
    expect(el().textContent).toContain('+51 969 485 100');
    expect(el().textContent).toContain('principal');
    expect(el().textContent).toContain('pausado');
  });

  it('en un evento nuevo marca el principal; marcar y desmarcar mantiene el orden', async () => {
    f.componentRef.setInput('predeterminar', true);
    f.detectChanges();
    const cantidades: number[] = [];
    f.componentInstance.disponibles.subscribe((n) => cantidades.push(n));
    http.expectOne('/api/admin/numeros-whatsapp').flush(LISTA);
    await paso();
    expect(f.componentInstance.seleccion()).toEqual(['r1']);
    expect(cantidades).toEqual([2]);
    casillas()[1].click();
    expect(f.componentInstance.seleccion()).toEqual(['r1', 'k1']);
    casillas()[0].click();
    expect(f.componentInstance.seleccion()).toEqual(['k1']);
  });

  it('en un evento que ya existe no cambia lo que tenía', async () => {
    f.componentRef.setInput('seleccion', ['k1']);
    f.detectChanges();
    http.expectOne('/api/admin/numeros-whatsapp').flush(LISTA);
    await paso();
    expect(casillas().map((c) => c.checked)).toEqual([false, true]);
  });

  it('si la lista falla, avisa sin tocar la selección y deja reintentar', async () => {
    f.componentRef.setInput('seleccion', ['k1']);
    f.detectChanges();
    http.expectOne('/api/admin/numeros-whatsapp').flush({}, { status: 503, statusText: 'x' });
    await paso();
    expect(el().textContent).toContain('El evento conserva los que ya tenía');
    expect(f.componentInstance.seleccion()).toEqual(['k1']);
    el().querySelector<HTMLButtonElement>('button')!.click();
    await paso();
    http.expectOne('/api/admin/numeros-whatsapp').flush(LISTA);
    await paso();
    expect(casillas()).toHaveLength(2);
  });

  it('sin números conectados manda a Ajustes', async () => {
    f.detectChanges();
    http.expectOne('/api/admin/numeros-whatsapp').flush([]);
    await paso();
    expect(el().textContent).toContain('Conéctalos en Ajustes');
  });
});
