import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FalloRedesAuto, RedesAutoApi } from '../../core/redes-auto/redes-auto-api';
import { RedesLimites, errorDeLimite, textoLimite } from './redes-limites';

describe('RedesLimites (Ajustes)', () => {
  const api = { cuentas: vi.fn(), cambiarLimites: vi.fn() };
  let fixture: ComponentFixture<RedesLimites>;
  let el: HTMLElement;
  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';

  async function montar() {
    TestBed.configureTestingModule({ providers: [{ provide: RedesAutoApi, useValue: api }] });
    fixture = TestBed.createComponent(RedesLimites);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }

  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.resetTestingModule();
  });

  it('muestra los topes por hora de cada cuenta y cuándo se avisa', async () => {
    api.cuentas.mockResolvedValue([
      { id: 'a', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA', limites: { privada_h: 100, dm_h: 200, publica_h: 60 } },
      { id: 'b', red: 'facebook', usuario: 'Renaser', estado: 'LIMITADA' },
    ]);
    await montar();
    expect(texto()).toContain('Instagram · @renaser');
    expect((el.querySelector('tbody tr input') as HTMLInputElement).value).toBe('100');
    expect(texto()).toContain('Descansando');
    expect(texto()).toContain('Cuándo te avisamos');
    expect(texto()).toContain('menos de 10 días');
    expect(textoLimite(undefined)).toBe('—');
    // sin tope conocido, el campo queda vacío: nunca un 0 inventado
    expect((el.querySelectorAll('tbody tr')[1].querySelector('input') as HTMLInputElement).value).toBe('');
  });

  it('valida cada tope contra el máximo de Meta, en llano', () => {
    expect(errorDeLimite('privada_h', '751')).toBe('Meta no deja más de 750 por hora.');
    expect(errorDeLimite('dm_h', '3751')).toBe('Meta no deja más de 3750 por hora.');
    expect(errorDeLimite('publica_h', '376')).toBe('Meta no deja más de 375 por hora.');
    expect(errorDeLimite('dm_h', '')).toContain('número entero');
    expect(errorDeLimite('dm_h', '-1')).toContain('número entero');
    expect(errorDeLimite('dm_h', '1.5')).toContain('número entero');
    expect(errorDeLimite('privada_h', '750')).toBeNull();
  });

  it('se puede bajar un tope y guardarlo; el botón espera a que haya un cambio válido', async () => {
    api.cuentas.mockResolvedValue([{ id: 'a', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA', limites: { privada_h: 600, dm_h: 3000, publica_h: 300 } }]);
    api.cambiarLimites.mockResolvedValue({ id: 'a', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA', limites: { privada_h: 300, dm_h: 3000, publica_h: 300 } });
    await montar();
    const guardar = () => el.querySelector('button.guardar') as HTMLButtonElement;
    const campo = () => el.querySelector('tbody tr input') as HTMLInputElement;
    expect(guardar().disabled).toBe(true);
    campo().value = '999';
    campo().dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(texto()).toContain('Meta no deja más de 750 por hora.');
    expect(guardar().disabled).toBe(true);
    campo().value = '300';
    campo().dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(guardar().disabled).toBe(false);
    guardar().click();
    await listo();
    expect(api.cambiarLimites).toHaveBeenCalledWith('a', { privadaH: 300 });
    expect(texto()).toContain('Guardado');
    expect(guardar().disabled).toBe(true);
  });

  it('si el CRM no acepta el cambio, lo dice y conserva lo escrito', async () => {
    api.cuentas.mockResolvedValue([{ id: 'a', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA', limites: { privada_h: 600 } }]);
    api.cambiarLimites.mockRejectedValue(new FalloRedesAuto(422, null, 'Hay algo en el formulario que el sistema no aceptó.'));
    await montar();
    const campo = el.querySelector('tbody tr input') as HTMLInputElement;
    campo.value = '700';
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (el.querySelector('button.guardar') as HTMLButtonElement).click();
    await listo();
    expect(texto()).toContain('Hay algo en el formulario');
    expect((el.querySelector('tbody tr input') as HTMLInputElement).value).toBe('700');
  });

  it('sin cuentas dice dónde conectarlas; si falla, deja reintentar', async () => {
    api.cuentas.mockResolvedValue([]);
    await montar();
    expect(texto()).toContain('Todavía no hay cuentas conectadas');
    api.cuentas.mockRejectedValue(new FalloRedesAuto(0, null, 'No hay conexión.'));
    fixture.componentInstance['cargar']();
    await listo();
    expect(texto()).toContain('No pudimos cargar los límites. No hay conexión.');
  });
});
