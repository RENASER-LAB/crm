import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FalloRedesAuto, RedesAutoApi } from '../../core/redes-auto/redes-auto-api';
import { RedesLimites, textoLimite } from './redes-limites';

describe('RedesLimites (Ajustes)', () => {
  const api = { cuentas: vi.fn() };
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
    expect(texto()).toContain('100');
    expect(texto()).toContain('Descansando');
    expect(texto()).toContain('Cuándo te avisamos');
    expect(texto()).toContain('menos de 10 días');
    expect(textoLimite(undefined)).toBe('—');
    // sin tope conocido, una raya, nunca un 0
    expect(el.querySelectorAll('tbody tr')[1].textContent).toContain('—');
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
