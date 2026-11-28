import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { PlaybooksPage } from './playbooks-page';

const CATALOGO = [
  { tipo: 'EVENTO_GRATUITO', nombre: 'Evento gratuito', disponible: true, modeloId: 'm1', variables: ['fecha'] },
  { tipo: 'RETIRO', nombre: 'Retiro', disponible: false, modeloId: null, variables: [] },
  { tipo: 'REACTIVACION', nombre: 'Reactivación', disponible: false, modeloId: null, variables: [] },
];

describe('PlaybooksPage', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<PlaybooksPage>;
  let el: HTMLElement;

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(PlaybooksPage);
    el = f.nativeElement as HTMLElement;
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/playbooks').flush(CATALOGO);
    await asentar();
  });
  afterEach(() => http.verify());

  async function asentar() {
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }
  const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === t)!;
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';

  it('lista los que tienen contenido con «Editar» y los demás aparte, sin botón', () => {
    expect(el.querySelectorAll('li[data-playbook]')).toHaveLength(1);
    expect(boton('Editar')).toBeTruthy();
    const aparte = el.querySelector('[data-sin-contenido]')!;
    expect(aparte.textContent).toContain('Sin contenido todavía: Retiro, Reactivación');
    expect(aparte.querySelector('button')).toBeNull();
  });

  it('antes de abrir el editor del modelo avisa que las campañas nuevas saldrán con el cambio', async () => {
    boton('Editar').click();
    f.detectChanges();
    expect(texto()).toContain('Estás editando el playbook de fábrica: las campañas nuevas saldrán con este cambio.');
    expect(el.querySelector('app-conversacion-bot')).toBeNull();
    http.expectNone('/api/admin/campanas/m1');

    boton('Abrir el editor').click();
    http.expectOne('/api/admin/campanas/m1').flush(campanaDePrueba({ id: 'm1', nombre: 'Modelo gratuito' }));
    await asentar();
    http.expectOne('/api/admin/campanas/m1/recorrido/flujo').flush({
      campanaId: 'm1', borradorRevision: 1, conteoPorEstado: [], versiones: [], versionVigente: null, tipo: 'GRATUITO',
      borrador: { tipo: 'GRATUITO', inicio: 'a', pasos: [{ id: 'a', titulo: 'Bienvenida', estado: 'INTERES', mensaje: { texto: 'Hola' }, opciones: [] }] },
    });
    await asentar();
    expect(el.querySelector('app-conversacion-bot')).not.toBeNull();
  });

  it('el editor del modelo no ofrece publicar', async () => {
    boton('Editar').click();
    f.detectChanges();
    boton('Abrir el editor').click();
    http.expectOne('/api/admin/campanas/m1').flush(campanaDePrueba({ id: 'm1' }));
    await asentar();
    http.expectOne('/api/admin/campanas/m1/recorrido/flujo').flush({
      campanaId: 'm1', borradorRevision: 1, conteoPorEstado: [], versiones: [], versionVigente: null, tipo: 'GRATUITO',
      borrador: { tipo: 'GRATUITO', inicio: 'a', pasos: [{ id: 'a', titulo: 'Bienvenida', estado: 'INTERES', mensaje: { texto: 'Hola' }, opciones: [] }] },
    });
    await asentar();
    expect(texto()).toContain('no se publican');
    expect(boton('Publicar cambios')).toBeUndefined();
    expect(texto()).not.toContain('Que el bot responda como siempre');
  });
});
