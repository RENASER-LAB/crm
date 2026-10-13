import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { EstadoTiktok, IR_A_URL } from '../../core/redes/tiktok-api';
import { SettingsStore } from '../../core/settings/settings-store';
import { ConexionTiktokVista, PERMISOS_TIKTOK, permisoEnPalabras } from './conexion-tiktok';

const SIN_CONECTAR: EstadoTiktok = { modo: 'tiktok', app: 'LISTA', conexion: 'SIN_CONECTAR' };

@Component({
  imports: [ConexionTiktokVista],
  template: `<app-conexion-tiktok [estado]="estado()" />`,
})
class Anfitrion {
  readonly estado = signal<EstadoTiktok>(SIN_CONECTAR);
}

/** Conectar o reconectar TikTok (specs/007, T031). */
describe('ConexionTiktokVista', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  let visitadas: string[];
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const boton = () => el().querySelector<HTMLButtonElement>('button.primary');
  const asentar = async () => {
    for (let i = 0; i < 3; i++) await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  function montar(estado: EstadoTiktok = SIN_CONECTAR, staff = 'Ana') {
    TestBed.inject(SettingsStore).staffUsuario.set(staff);
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.estado.set(estado);
    f.detectChanges();
  }

  beforeEach(() => {
    visitadas = [];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: IR_A_URL, useValue: (url: string) => visitadas.push(url) },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.removeItem('crm.staffUsuario');
  });

  it('sin conectar: qué pide el CRM en palabras, solo lectura, y «Conectar TikTok»', () => {
    montar();
    expect(el().querySelector('h2')?.textContent?.trim()).toBe('Conectar la cuenta de TikTok');
    expect(
      [...el().querySelectorAll('.permisos-tiktok li')].map((li) => li.textContent?.trim()),
    ).toEqual(PERMISOS_TIKTOK.map((p) => p.texto));
    expect(texto()).toContain('nunca publicar ni mandar mensajes');
    expect(boton()?.textContent?.trim()).toBe('Conectar TikTok');
  });

  it('«Conectar TikTok» pide la URL con el nombre de Ajustes y va a ella', async () => {
    montar(SIN_CONECTAR, '  Ana  ');
    boton()!.click();
    f.detectChanges();
    expect(boton()!.disabled).toBe(true);
    expect(boton()!.textContent?.trim()).toBe('Abriendo TikTok…');
    const req = http.expectOne('/api/admin/redes/tiktok/conexion');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ staffUsuario: 'Ana' });
    req.flush({ urlAutorizacion: 'https://www.tiktok.com/v2/auth/authorize/?state=x' });
    await asentar();
    expect(visitadas).toEqual(['https://www.tiktok.com/v2/auth/authorize/?state=x']);
  });

  it('si el servidor no da la URL, lo dice y deja volver a intentarlo', async () => {
    montar();
    boton()!.click();
    http
      .expectOne('/api/admin/redes/tiktok/conexion')
      .flush({ codigo: 'SIN_APP' }, { status: 503, statusText: 'No disponible' });
    await asentar();
    expect(visitadas).toEqual([]);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'TikTok no está disponible todavía',
    );
    expect(boton()!.disabled).toBe(false);
  });

  it('sin nombre en Ajustes no hay botón: lo dice y enlaza a Ajustes', () => {
    montar(SIN_CONECTAR, '');
    expect(boton()).toBeNull();
    expect(texto()).toContain('Pon tu nombre en Ajustes para conectar');
    expect(el().querySelector('a')?.getAttribute('href')).toBe('/ajustes');
  });

  it('hay que reconectar: el motivo, «Reconectar TikTok» y la última foto', () => {
    montar({
      modo: 'tiktok',
      app: 'LISTA',
      conexion: 'RECONECTAR',
      motivo: 'TikTok rechazó la renovación del permiso.',
      cuenta: { usuario: 'centro_prueba' },
      ultimaFoto: '2026-10-12',
    });
    expect(el().querySelector('h2')?.textContent?.trim()).toBe('Hay que reconectar TikTok');
    expect(el().querySelector('[role="note"]')?.textContent).toContain(
      '@centro_prueba: TikTok rechazó la renovación del permiso.',
    );
    expect(boton()?.textContent?.trim()).toBe('Reconectar TikTok');
    expect(el().querySelector('[data-ultima-foto]')?.textContent).toContain('12/10/2026');
  });

  it('sin la app en el servidor: «No disponible todavía», sin botón ni permisos', () => {
    montar({ modo: 'tiktok', app: 'FALTA', conexion: 'SIN_CONECTAR' });
    expect(el().querySelector('h2')?.textContent?.trim()).toBe('TikTok no está disponible todavía');
    expect(texto()).toContain('Instagram, Facebook');
    expect(boton()).toBeNull();
    expect(el().querySelector('.permisos-tiktok')).toBeNull();
  });

  it('dice qué permisos faltaron, en palabras, y el modo de prueba', () => {
    montar({ ...SIN_CONECTAR, modo: 'fake', faltanPermisos: ['video.list', 'otro.permiso'] });
    expect(texto()).toContain(
      'faltó aceptar: Sus vídeos públicos, con sus vistas, «me gusta», comentarios y compartidos. otro.permiso',
    );
    expect(texto()).toContain('Modo de prueba');
    expect(permisoEnPalabras('user.info.stats')).toContain('seguidores');
  });
});
