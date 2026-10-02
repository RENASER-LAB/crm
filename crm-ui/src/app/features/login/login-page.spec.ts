import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Sesion } from '../../core/auth/sesion';
import { LoginPage } from './login-page';

/**
 * El aspecto nuevo del login (specs/004, T015) con la misma lógica: el campo `clave`, la etiqueta
 * «Clave del panel» y el botón «Entrar» que usa `e2e/maestro/comun/entrar.yaml`, y la vuelta
 * segura a `?volver=`.
 */
describe('LoginPage (specs/004, T015)', () => {
  let f: ComponentFixture<LoginPage>;
  const entrar = vi.fn<(clave: string, recordar: boolean) => Promise<boolean>>();

  beforeEach(() => {
    localStorage.clear();
    entrar.mockReset();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: Sesion, useValue: { entrar } }],
    });
  });

  const raiz = () => f.nativeElement as HTMLElement;
  const campo = () => raiz().querySelector('input[name="clave"]') as HTMLInputElement;
  const boton = () => raiz().querySelector('button[type="submit"]') as HTMLButtonElement;
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };

  async function montar(entradas: { volver?: string; vencida?: string } = {}): Promise<void> {
    f = TestBed.createComponent(LoginPage);
    for (const [k, v] of Object.entries(entradas)) f.componentRef.setInput(k, v);
    await listo();
  }

  async function escribirYEnviar(clave: string): Promise<void> {
    campo().value = clave;
    campo().dispatchEvent(new Event('input'));
    await listo();
    raiz().querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await listo();
  }

  it('lleva la marca de Apariencia en el panel marino y el formulario de siempre', async () => {
    await montar();
    const panel = raiz().querySelector('.panel-marca')!;
    expect(panel.querySelector('.marca-nombre')?.textContent).toBe('Renaser');
    expect(panel.querySelector('.marca-sub')?.textContent).toBe('CRM de eventos');
    expect(raiz().querySelector('h1')?.textContent).toBe('Entrar al panel');

    expect(raiz().querySelector('.campo span')?.textContent).toBe('Clave del panel');
    expect(campo().type).toBe('password');
    expect(campo().autocomplete).toBe('current-password');
    expect(boton().textContent?.trim()).toBe('Entrar');
    expect(boton().disabled).toBe(true);
  });

  it('con la clave buena entra y vuelve a la ruta pedida', async () => {
    entrar.mockResolvedValue(true);
    await montar({ volver: '/eventos/e1' });
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    await escribirYEnviar('dev');
    expect(entrar).toHaveBeenCalledWith('dev', false);
    expect(navegar).toHaveBeenCalledWith('/eventos/e1');
  });

  it('un ?volver= de fuera del CRM no saca a nadie: va a Inicio', async () => {
    entrar.mockResolvedValue(true);
    await montar({ volver: 'https://otro-sitio.example' });
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    await escribirYEnviar('dev');
    expect(navegar).toHaveBeenCalledWith('/inicio');
  });

  it('con la clave mala lo dice y no navega', async () => {
    entrar.mockResolvedValue(false);
    await montar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    await escribirYEnviar('mala');
    expect(raiz().querySelector('[role="alert"]')?.textContent).toBe('Clave incorrecta.');
    expect(campo().getAttribute('aria-invalid')).toBe('true');
    expect(navegar).not.toHaveBeenCalled();
  });

  it('avisa cuando la sesión venció', async () => {
    await montar({ vencida: '1' });
    expect(raiz().querySelector('[role="status"]')?.textContent).toContain('Tu sesión venció');
  });
});
