import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Sesion } from '../core/auth/sesion';
import { AtencionPendiente } from '../core/conversaciones/atencion-pendiente';
import { CapturasPendientes } from '../core/pagos/capturas-pendientes';
import { MenuMovil } from './menu-movil';

@Component({ template: '' })
class Vacia {}

describe('MenuMovil (specs/004, T014)', () => {
  let f: ComponentFixture<MenuMovil>;
  const activa = signal(true);
  const pendientes = signal(0);
  const capturas = signal(0);
  const salir = vi.fn();

  beforeEach(() => {
    activa.set(true);
    pendientes.set(0);
    capturas.set(0);
    salir.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Vacia }]),
        { provide: Sesion, useValue: { activa, salir } },
        { provide: AtencionPendiente, useValue: { total: pendientes } },
        { provide: CapturasPendientes, useValue: { total: capturas } },
      ],
    });
  });

  const raiz = () => f.nativeElement as HTMLElement;
  const hoja = () => raiz().querySelector('.hoja') as HTMLElement | null;
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };

  async function montar(url = '/inicio'): Promise<void> {
    await TestBed.inject(Router).navigateByUrl(url);
    f = TestBed.createComponent(MenuMovil);
    f.componentRef.setInput('url', url);
    await listo();
  }

  async function abrirMas(): Promise<void> {
    (raiz().querySelector('.tabbar button') as HTMLButtonElement).click();
    await listo();
  }

  it('abajo van Inicio, Conversaciones, Marcas, Escáner y «Más»', async () => {
    await montar();
    const tabs = [...raiz().querySelectorAll('.tabbar > a, .tabbar > button')].map((t) => t.textContent?.trim());
    expect(tabs).toEqual(['Inicio', 'Conversaciones', 'Marcas', 'Escáner', 'Más']);
  });

  it('la pestaña de Conversaciones lleva el contador urgente, y con 0 no se pinta', async () => {
    await montar();
    const conversaciones = () => [...raiz().querySelectorAll('.tabbar a')].find((a) => a.textContent?.includes('Conversaciones'))!;
    expect(conversaciones().querySelector('.cont')).toBeNull();

    pendientes.set(4);
    await listo();
    const cont = conversaciones().querySelector('.cont')!;
    expect(cont.textContent?.trim()).toBe('4');
    expect(cont.classList).toContain('urgente');
    expect(cont.getAttribute('aria-label')).toBe('4 necesitan a una persona');
  });

  it('«Más» abre la hoja con los grupos nuevos y «Próximamente» al final', async () => {
    await montar();
    expect(hoja()).toBeNull();
    await abrirMas();
    const titulos = [...hoja()!.querySelectorAll('.titulo')].map((t) => t.textContent?.trim());
    expect(titulos).toEqual(['Campaña', 'Personas', 'Puerta', 'Resultados', 'Próximamente']);
    const enlaces = [...hoja()!.querySelectorAll('a')].map((a) => a.textContent?.trim());
    expect(enlaces).toContain('Plantillas');
    expect(enlaces).toContain('Oportunidades');
    expect(enlaces).toContain('Ajustes');
  });

  it('«Pagos por validar» está en la hoja con su contador de capturas', async () => {
    capturas.set(3);
    await montar();
    await abrirMas();
    const enlace = [...hoja()!.querySelectorAll('a')].find((a) => a.textContent?.includes('Pagos por validar'))!;
    expect(enlace.getAttribute('href')).toBe('/pagos');
    expect(enlace.querySelector('.cont')?.getAttribute('aria-label')).toBe('3 pagos por validar');
  });

  it('los «Próximamente» se ven pero no navegan', async () => {
    await montar();
    await abrirMas();
    const proximos = [...hoja()!.querySelectorAll('.proximos button')] as HTMLButtonElement[];
    expect(proximos.map((b) => b.textContent?.trim())).toEqual([
      'Llamadas',
      'Tickets',
      'Gestión de equipo',
    ]);
    expect(hoja()!.querySelectorAll('.proximos a')).toHaveLength(0);
    for (const b of proximos) expect(b.getAttribute('aria-disabled')).toBe('true');

    proximos[1].click();
    await listo();
    expect(TestBed.inject(Router).url).toBe('/inicio');
    expect(hoja()).not.toBeNull();
  });

  it('«Salir» está en la hoja solo con la sesión abierta', async () => {
    await montar();
    await abrirMas();
    const boton = [...hoja()!.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Salir')!;
    boton.click();
    expect(salir).toHaveBeenCalledOnce();

    activa.set(false);
    await listo();
    expect([...hoja()!.querySelectorAll('button')].some((b) => b.textContent?.trim() === 'Salir')).toBe(false);
  });

  it('se cierra sola al navegar', async () => {
    await montar();
    await abrirMas();
    f.componentRef.setInput('url', '/kpis');
    await listo();
    expect(hoja()).toBeNull();
  });
});
