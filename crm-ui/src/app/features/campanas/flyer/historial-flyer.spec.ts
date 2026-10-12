import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, VersionFlyer, VersionResumen } from '../../../core/api/models';
import { HistorialFlyer } from './historial-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const VERSIONES: VersionResumen[] = [
  {
    id: 'v3',
    numero: 3,
    angulo: 'RECUPERA',
    origen: 'IA',
    diseno: 'DORADO',
    desdeChat: true,
    titular: 'Vuelve a decidir',
    titularAcento: 'con la cabeza tranquila',
    veredicto: null,
    bloqueada: false,
    enUso: false,
    costo: 0.0042,
    creadoEn: '2026-10-07T15:10:00Z',
  },
  {
    id: 'v2',
    numero: 2,
    angulo: 'ESPEJO',
    origen: 'PERSONA',
    titular: 'Llevas años decidiendo',
    titularAcento: 'por todos menos por ti',
    veredicto: 'NO_SIRVE',
    motivoValoracion: 'Suena a anuncio',
    bloqueada: false,
    enUso: false,
    costo: null,
    creadoEn: '2026-10-06T20:00:00Z',
  },
  {
    id: 'v1',
    numero: 1,
    angulo: 'ESPEJO',
    origen: 'IA',
    titular: 'Resuelves lo de todos',
    titularAcento: 'menos lo tuyo',
    veredicto: 'SIRVE',
    bloqueada: false,
    enUso: true,
    costo: null,
    creadoEn: '2026-10-06T19:00:00Z',
  },
];

@Component({
  imports: [HistorialFlyer],
  template: `<app-historial-flyer
    campanaId="c1"
    [versiones]="versiones()"
    [abierta]="abierta()"
    [archivada]="archivada()"
    (abrir)="abiertas.push($event)"
    (valorada)="valoradas.push($event)"
    (enUso)="enUso.push($event)"
    (rechazada)="rechazadas.push($event)"
  />`,
})
class Anfitrion {
  readonly versiones = signal<VersionResumen[]>(VERSIONES);
  readonly abierta = signal<string | null>('v1');
  readonly archivada = signal(false);
  readonly abiertas: string[] = [];
  readonly valoradas: VersionFlyer[] = [];
  readonly enUso: FlyerVista[] = [];
  readonly rechazadas: string[] = [];
}

/** El historial de versiones del flyer (specs/003, US3, T039). */
describe('HistorialFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const fila = (n: number) =>
    [...el().querySelectorAll<HTMLLIElement>('.historial > li')].find((li) =>
      li.textContent?.trim().startsWith(`v${n} ·`),
    )!;
  const boton = (n: number, etiqueta: string) =>
    [...fila(n).querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
  });

  afterEach(() => http.verify());

  it('cada versión con su número, ángulo, origen, fecha, costo, titular y valoración', () => {
    const v3 = fila(3).textContent!.replace(/\s+/g, ' ');
    expect(v3).toContain('v3 · Lo que recupera · dorado');
    // La que salió del chat lo dice (T060); las de antes de la ampliación son editoriales.
    expect(v3).toContain('IA · chat ·');
    expect(fila(1).textContent!.replace(/\s+/g, ' ')).toContain('v1 · El espejo · editorial');
    expect(fila(2).textContent!.replace(/\s+/g, ' ')).toContain('A mano ·');
    expect(v3).toContain('Vuelve a decidir con la cabeza tranquila');
    expect(v3).toContain('IA ·');
    expect(v3).toContain('US$ 0.0042');

    const v2 = fila(2).textContent!.replace(/\s+/g, ' ');
    expect(v2).toContain('A mano');
    expect(v2).toContain('sin IA');
    expect(v2).toContain('No sirve');
    expect(v2).toContain('Por qué no sirve: Suena a anuncio');

    const v1 = fila(1).textContent!.replace(/\s+/g, ' ');
    expect(v1).toContain('En uso');
    expect(v1).toContain('Sirve');
    expect(v1).toContain('costo desconocido');
    expect(v1).not.toContain('0.0000');
  });

  it('la abierta se marca; las demás se abren arriba', () => {
    expect(fila(1).getAttribute('aria-current')).toBe('true');
    expect(fila(1).textContent).toContain('Es la que se ve arriba');
    expect(boton(1, 'Abrir')).toBeUndefined();

    boton(3, 'Abrir')!.click();
    expect(f.componentInstance.abiertas).toEqual(['v3']);
  });

  it('«Poner en uso» va desactivado en «no sirve» y con hallazgos, con el motivo a la vista', () => {
    const noSirve = boton(2, 'Poner en uso')!;
    expect(noSirve.disabled).toBe(true);
    const porQue = el().querySelector(`#${noSirve.getAttribute('aria-describedby')}`);
    expect(porQue?.textContent).toContain('Marcada «no sirve»: no se puede poner en uso');

    f.componentInstance.versiones.set([
      { ...VERSIONES[0], bloqueada: true },
      ...VERSIONES.slice(1),
    ]);
    f.detectChanges();
    expect(fila(3).textContent).toContain('Con hallazgos');
    expect(boton(3, 'Poner en uso')!.disabled).toBe(true);
    expect(fila(3).textContent).toContain('Tiene hallazgos abiertos');

    // La que está en uso no ofrece ponerse en uso otra vez.
    expect(boton(1, 'Poner en uso')).toBeUndefined();
  });

  it('poner en uso emite el flyer; un 409 dice el motivo y pide recargar la versión', async () => {
    boton(3, 'Poner en uso')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/en-uso` });
    expect(req.request.body).toEqual({ versionId: 'v3' });
    req.flush({ campanaId: 'c1', versionEnUso: { id: 'v3', numero: 3 } });
    await asentar();
    expect(f.componentInstance.enUso.at(-1)?.versionEnUso?.id).toBe('v3');

    boton(3, 'Poner en uso')!.click();
    http
      .expectOne({ method: 'PUT', url: `${BASE}/en-uso` })
      .flush(
        { detail: 'La v3 tiene hallazgos abiertos: corrígela o descarta los hallazgos' },
        { status: 409, statusText: 'Conflict' },
      );
    await asentar();
    expect(fila(3).querySelector('[role="alert"]')?.textContent).toContain(
      'La v3 tiene hallazgos abiertos',
    );
    expect(f.componentInstance.rechazadas).toEqual(['v3']);
  });

  it('«Sirve» guarda al momento; «No sirve» pide un motivo opcional en la misma fila', async () => {
    boton(3, 'Sirve')!.click();
    const sirve = http.expectOne({ method: 'PUT', url: `${BASE}/versiones/v3/valoracion` });
    expect(sirve.request.body).toEqual({ veredicto: 'SIRVE', motivo: null });
    sirve.flush({ id: 'v3', veredicto: 'SIRVE' });
    await asentar();
    expect(f.componentInstance.valoradas.at(-1)?.veredicto).toBe('SIRVE');

    boton(3, 'No sirve')!.click();
    f.detectChanges();
    expect(fila(3).textContent).not.toContain('está en uso');
    const area = fila(3).querySelector('textarea')!;
    expect(area.maxLength).toBe(300);
    area.value = '  Promete demasiado  ';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(3, 'Guardar «no sirve»')!.click();
    const noSirve = http.expectOne({ method: 'PUT', url: `${BASE}/versiones/v3/valoracion` });
    expect(noSirve.request.body).toEqual({ veredicto: 'NO_SIRVE', motivo: 'Promete demasiado' });
    noSirve.flush({ id: 'v3', veredicto: 'NO_SIRVE', motivoValoracion: 'Promete demasiado' });
    await asentar();
    expect(fila(3).querySelector('textarea')).toBeNull();

    // Sin motivo también vale.
    boton(3, 'No sirve')!.click();
    f.detectChanges();
    boton(3, 'Guardar «no sirve»')!.click();
    const sinMotivo = http.expectOne({ method: 'PUT', url: `${BASE}/versiones/v3/valoracion` });
    expect(sinMotivo.request.body).toEqual({ veredicto: 'NO_SIRVE', motivo: null });
    sinMotivo.flush({ id: 'v3', veredicto: 'NO_SIRVE' });
    await asentar();
  });

  it('antes de marcar «no sirve» la versión en uso avisa de que sale de uso', () => {
    boton(1, 'No sirve')!.click();
    f.detectChanges();
    expect(fila(1).textContent).toContain(
      'está en uso: al marcarla «no sirve» sale de uso, y la campaña se queda sin versión en uso',
    );
    expect(boton(1, 'Marcar «no sirve» y sacarla de uso')).toBeDefined();

    boton(1, 'Cancelar')!.click();
    f.detectChanges();
    expect(fila(1).querySelector('textarea')).toBeNull();
    http.expectNone(`${BASE}/versiones/v1/valoracion`);
  });

  it('en una versión ya «no sirve», el motivo se puede corregir', () => {
    boton(2, 'No sirve')!.click();
    f.detectChanges();
    expect(fila(2).querySelector('textarea')!.value).toBe('Suena a anuncio');
  });

  it('un error al valorar se dice en su fila', async () => {
    boton(3, 'Sirve')!.click();
    http
      .expectOne({ method: 'PUT', url: `${BASE}/versiones/v3/valoracion` })
      .flush({}, { status: 500, statusText: 'Error' });
    await asentar();
    expect(fila(3).querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudo guardar la valoración',
    );
    expect(f.componentInstance.valoradas).toEqual([]);
  });

  it('con la campaña archivada solo se abre', () => {
    f.componentInstance.archivada.set(true);
    f.detectChanges();
    for (const n of [1, 2, 3]) {
      expect(boton(n, 'Poner en uso')).toBeUndefined();
      expect(boton(n, 'Sirve')).toBeUndefined();
      expect(boton(n, 'No sirve')).toBeUndefined();
    }
    expect(boton(3, 'Abrir')).toBeDefined();
    expect(el().textContent).not.toContain('Marcada «no sirve»: no se puede poner en uso');
  });
});
