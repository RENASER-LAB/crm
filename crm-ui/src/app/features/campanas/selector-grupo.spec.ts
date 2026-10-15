import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GrupoWhatsapp, GruposApi } from '../../core/grupos/grupos-api';
import { SelectorGrupo } from './selector-grupo';

const grupo = (id: string, nombre: string, activo = true): GrupoWhatsapp => ({
  id, nombre, enlace: 'https://chat.whatsapp.com/' + id.padEnd(22, 'x'), ciudades: [nombre], fueraDelPeru: false, activo, revision: 1,
  enUso: { campanas: 0, eventos: 0 },
});

describe('SelectorGrupo', () => {
  const api = { listar: vi.fn(), deCampana: vi.fn(), deEvento: vi.fn(), asignarACampana: vi.fn(), asignarAEvento: vi.fn(), crear: vi.fn() };
  let fixture: ComponentFixture<SelectorGrupo>;
  let el: HTMLElement;

  async function montar(tipo: 'campana' | 'evento', id: string | null) {
    TestBed.configureTestingModule({ providers: [{ provide: GruposApi, useValue: api }] });
    fixture = TestBed.createComponent(SelectorGrupo);
    fixture.componentRef.setInput('tipo', tipo);
    fixture.componentRef.setInput('id', id);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }

  const listo = async () => {
    // El selector carga desde un efecto: se deja correr lo pendiente antes de mirar.
    await fixture.whenStable();
    await new Promise((r) => setTimeout(r));
    fixture.detectChanges();
    await new Promise((r) => setTimeout(r));
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const select = () => el.querySelector<HTMLSelectElement>('select')!;
  const elegir = async (valor: string) => {
    select().value = valor;
    select().dispatchEvent(new Event('change'));
    await listo();
  };

  beforeEach(() => {
    vi.resetAllMocks();
    api.listar.mockResolvedValue([grupo('aqp', 'Arequipa'), grupo('cusco', 'Cusco'), grupo('viejo', 'Viejo', false)]);
  });

  it('una campaña sin grupo propio usa el del evento y lo dice', async () => {
    api.deCampana.mockResolvedValue({ propioId: null, efectivo: { grupoId: 'cusco', nombre: 'Cusco', origen: 'EVENTO' } });
    await montar('campana', 'c1');
    expect(texto()).toContain('Usa el del evento: Cusco.');
    expect([...select().options].map((o) => o.textContent?.trim())).toEqual([
      'Ninguno propio (usa el del evento o el general)', 'Arequipa', 'Cusco',
    ]);
  });

  it('sin grupo alguno avisa que el bot usará el general', async () => {
    api.deCampana.mockResolvedValue({ propioId: null, efectivo: null });
    await montar('campana', 'c1');
    expect(texto()).toContain('Sin grupo: el bot usará el general.');
  });

  it('elegir guarda al instante y avisa para que «Lista para publicar» se vuelva a leer', async () => {
    api.deCampana.mockResolvedValue({ propioId: null, efectivo: null });
    api.asignarACampana.mockResolvedValue({ propioId: 'aqp', efectivo: { grupoId: 'aqp', nombre: 'Arequipa', origen: 'CAMPANA' } });
    await montar('campana', 'c1');
    const avisos: unknown[] = [];
    fixture.componentInstance.cambiado.subscribe((a) => avisos.push(a));
    await elegir('aqp');
    expect(api.asignarACampana).toHaveBeenCalledWith('c1', 'aqp');
    expect(avisos).toHaveLength(1);
    expect(texto()).toContain('El bot lo manda a quien sea de su zona');
  });

  it('en el alta no guarda: solo avisa lo elegido', async () => {
    await montar('campana', null);
    const elegidos: Array<string | null> = [];
    fixture.componentInstance.elegido.subscribe((g) => elegidos.push(g));
    await elegir('cusco');
    expect(elegidos).toEqual(['cusco']);
    expect(api.asignarACampana).not.toHaveBeenCalled();
    expect(api.deCampana).not.toHaveBeenCalled();
  });

  it('el del evento: el grupo apagado se ve como apagado y avisa que el bot no lo manda', async () => {
    api.deEvento.mockResolvedValue({ propioId: 'viejo', efectivo: null });
    await montar('evento', 'e1');
    expect([...select().options].some((o) => o.textContent?.includes('Viejo (apagado)'))).toBe(true);
    expect(texto()).toContain('Ese grupo está apagado');
  });

  it('«+ Nuevo grupo» abre el formulario aquí mismo y deja elegido el creado', async () => {
    api.deCampana.mockResolvedValue({ propioId: null, efectivo: null });
    const tacna = grupo('tacna', 'Tacna');
    api.crear.mockResolvedValue(tacna);
    api.asignarACampana.mockResolvedValue({ propioId: 'tacna', efectivo: { grupoId: 'tacna', nombre: 'Tacna', origen: 'CAMPANA' } });
    await montar('campana', 'c1');
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Nuevo grupo'))!.click();
    fixture.detectChanges();
    const campo = (s: string, v: string) => {
      const i = el.querySelector<HTMLInputElement>(s)!;
      i.value = v;
      i.dispatchEvent(new Event('input'));
    };
    campo('form input[placeholder="Ej.: Tacna"]', 'Tacna');
    campo('form input[placeholder^="https://chat"]', 'https://chat.whatsapp.com/ABCDEFGHIJKLMNOPQRSTUV');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    await listo();
    expect(api.crear).toHaveBeenCalled();
    expect(api.asignarACampana).toHaveBeenCalledWith('c1', 'tacna');
    expect(el.querySelector('form')).toBeNull();
  });
});
