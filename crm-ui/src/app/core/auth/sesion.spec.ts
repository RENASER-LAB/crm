import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { destinoSeguro } from '../../features/login/login-page';
import { Sesion, cabeceraBasica } from './sesion';
import { conSesion } from './sesion.guard';
import { sesionInterceptor } from './sesion.interceptor';

describe('Sesion del panel', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let sesion: Sesion;

  beforeEach(() => {
    sessionStorage.clear();
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(withInterceptors([sesionInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    sesion = TestBed.inject(Sesion);
  });

  afterEach(() => backend.verify());

  it('arma la cabecera de Caddy con el usuario puerta, tambien con tildes', () => {
    expect(cabeceraBasica('clave')).toBe(`Basic ${btoa('puerta:clave')}`);
    expect(cabeceraBasica('señal')).toBe('Basic cHVlcnRhOnNlw7FhbA==');
  });

  it('una clave valida abre la sesion y se manda en cada llamada a /api', async () => {
    const entrada = sesion.entrar('buena', false);
    backend.expectOne((r) => r.url === '/api/asistentes').flush({ items: [] });
    expect(await entrada).toBe(true);
    expect(sesion.activa()).toBe(true);

    const pedido = firstValueFrom(http.get('/api/asistentes'));
    const req = backend.expectOne('/api/asistentes');
    expect(req.request.headers.get('Authorization')).toBe(cabeceraBasica('buena'));
    req.flush({});
    await pedido;
    expect(localStorage.length).toBe(0); // sin «recordar», nada queda en el equipo
  });

  it('al entrar deja la clave para el generador de landings (cookie) y al salir la borra', async () => {
    const entrada = sesion.entrar('buena', false);
    backend.expectOne((r) => r.url === '/api/asistentes').flush({ items: [] });
    await entrada;
    expect(document.cookie).toContain(`rn_generador=${btoa('puerta:buena')}`);
    sesion.salir();
    expect(document.cookie).not.toContain('rn_generador');
  });

  it('una clave mala no abre la sesion', async () => {
    const entrada = sesion.entrar('mala', true);
    backend.expectOne((r) => r.url === '/api/asistentes').flush(null, { status: 401, statusText: 'No' });
    expect(await entrada).toBe(false);
    expect(sesion.activa()).toBe(false);
  });

  it('un 401 con la sesion abierta la cierra', async () => {
    const entrada = sesion.entrar('buena', false);
    backend.expectOne((r) => r.url === '/api/asistentes').flush({});
    await entrada;

    const pedido = firstValueFrom(http.get('/api/eventos/x/metricas')).catch(() => null);
    backend.expectOne('/api/eventos/x/metricas').flush(null, { status: 401, statusText: 'No' });
    await pedido;
    expect(sesion.activa()).toBe(false);
  });

  it('sin sesion, las pantallas del panel mandan al login y recuerdan a donde volver', () => {
    const router = TestBed.inject(Router);
    const destino = TestBed.runInInjectionContext(() =>
      conSesion({} as never, { url: '/eventos/123' } as never),
    );
    expect(router.serializeUrl(destino as never)).toBe('/login?volver=%2Feventos%2F123');
  });
});

describe('Login · a donde volver', () => {
  it('solo rutas internas: nada de sacar a nadie a otro sitio', () => {
    expect(destinoSeguro('/asistentes')).toBe('/asistentes');
    expect(destinoSeguro('https://malo.example')).toBe('/inicio');
    expect(destinoSeguro('//malo.example')).toBe('/inicio');
    expect(destinoSeguro('/login')).toBe('/inicio');
    expect(destinoSeguro(undefined)).toBe('/inicio');
  });
});
