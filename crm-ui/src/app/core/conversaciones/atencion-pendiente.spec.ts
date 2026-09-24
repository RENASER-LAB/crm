import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AtencionPendiente, URL_PENDIENTES, tituloConContador } from './atencion-pendiente';

describe('tituloConContador', () => {
  it('antepone (N) solo si hay pendientes, y no apila prefijos', () => {
    expect(tituloConContador('Renaser CRM', 3)).toBe('(3) Renaser CRM');
    expect(tituloConContador('(3) Renaser CRM', 5)).toBe('(5) Renaser CRM');
    expect(tituloConContador('(3) Renaser CRM', 0)).toBe('Renaser CRM');
    expect(tituloConContador('Renaser CRM', 0)).toBe('Renaser CRM');
  });
});

describe('AtencionPendiente', () => {
  let http: HttpTestingController;
  let visibilidad: DocumentVisibilityState;

  const conSesion = (activa: boolean) => {
    if (activa) sessionStorage.setItem('renaser.sesion', 'Basic cHVlcnRhOng=');
    else sessionStorage.removeItem('renaser.sesion');
    localStorage.removeItem('renaser.sesion');
  };

  beforeEach(() => {
    visibilidad = 'visible';
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibilidad });
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(Title).setTitle('Renaser CRM');
  });

  afterEach(() => {
    conSesion(false);
    http.verify();
  });

  it('con la pestaña visible pregunta el total y lo pone en la pestaña', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);

    const consulta = atencion.consultar();
    http.expectOne(URL_PENDIENTES).flush({ items: [], total: 4 });
    await consulta;
    TestBed.tick();

    expect(atencion.total()).toBe(4);
    expect(TestBed.inject(Title).getTitle()).toBe('(4) Renaser CRM');
  });

  it('con 0 el título queda limpio', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);
    atencion.total.set(2);
    TestBed.tick();

    const consulta = atencion.consultar();
    http.expectOne(URL_PENDIENTES).flush({ items: [], total: 0 });
    await consulta;
    TestBed.tick();

    expect(TestBed.inject(Title).getTitle()).toBe('Renaser CRM');
  });

  it('con la pestaña oculta no llama a la API', async () => {
    conSesion(true);
    visibilidad = 'hidden';
    await TestBed.inject(AtencionPendiente).consultar();
    http.expectNone(URL_PENDIENTES);
  });

  it('sin sesión no llama a la API', async () => {
    conSesion(false);
    await TestBed.inject(AtencionPendiente).consultar();
    http.expectNone(URL_PENDIENTES);
  });

  it('un fallo deja el número que había', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);
    atencion.total.set(2);

    const consulta = atencion.consultar();
    http.expectOne(URL_PENDIENTES).flush('caído', { status: 502, statusText: 'Bad Gateway' });
    await consulta;

    expect(atencion.total()).toBe(2);
  });
});
