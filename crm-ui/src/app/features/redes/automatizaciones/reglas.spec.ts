import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { EventosStore } from '../../../core/eventos/eventos-store';
import { OpcionesCampana } from '../../../core/redes-auto/opciones-campana';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi, Regla } from '../../../core/redes-auto/redes-auto-api';
import { ReglasAuto } from './reglas';

const IG: CuentaAuto = { id: 'c1', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA' };
const REGLA: Regla = {
  id: 'r1',
  cuenta_id: 'c1',
  alcance: 'PUBLICACION',
  publicacion_externa: 'm1',
  publicacion_titulo: 'Reel del 12/10',
  disparador: 'PALABRA_EN_COMENTARIO',
  parametros: { palabras: ['catálogo'], modo: 'PALABRA_EXACTA', excluir: ['no quiero'] },
  acciones: [{ tipo: 'RESPONDER_PUBLICO' }, { tipo: 'ENVIAR_DM', texto: 'Hola, el catálogo', boton: { titulo: 'Ir a WhatsApp', destino: 'WHATSAPP' } }],
  prioridad: 100,
  campana_id: 'camp1',
  campana_nombre: 'Octubre',
  etiqueta: 'reel',
  variaciones: ['Te escribimos por privado'],
  activa: true,
};

describe('ReglasAuto', () => {
  const api = {
    reglas: vi.fn(), cuentas: vi.fn(), activarRegla: vi.fn(), borrarRegla: vi.fn(),
    crearRegla: vi.fn(), cambiarRegla: vi.fn(), publicaciones: vi.fn(), simularCompleto: vi.fn(),
  };
  let fixture: ComponentFixture<ReglasAuto>;
  let el: HTMLElement;

  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const boton = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t) as HTMLButtonElement | undefined;
  const escribir = (selector: string, valor: string) => {
    const campo = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  async function montar() {
    TestBed.configureTestingModule({
      providers: [
        { provide: RedesAutoApi, useValue: api },
        { provide: OpcionesCampana, useValue: { deEventos: vi.fn().mockResolvedValue([{ id: 'camp1', nombre: 'Octubre', codigo: 'oct', evento: 'Evento' }]) } },
        { provide: EventosStore, useValue: { eventos: { value: signal([{ id: 'e1', nombre: 'Evento' }]) } } },
      ],
    });
    fixture = TestBed.createComponent(ReglasAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }

  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.resetTestingModule();
    api.reglas.mockResolvedValue([REGLA]);
    api.cuentas.mockResolvedValue([IG]);
    api.publicaciones.mockResolvedValue([{ id: 'm1', titulo: 'Reel del 12/10' }, { id: 'm2', titulo: 'Foto del taller' }]);
  });

  it('lista las reglas con lo que disparan, dónde y en qué cuenta', async () => {
    await montar();
    expect(texto()).toContain('«catálogo»');
    expect(texto()).toContain('Reel del 12/10');
    expect(texto()).toContain('Instagram @renaser');
    expect(texto()).toContain('La palabra sola');
    expect(texto()).toContain('Octubre');
  });

  it('sin reglas invita a crear la primera', async () => {
    api.reglas.mockResolvedValue([]);
    await montar();
    expect(texto()).toContain('Todavía no hay reglas');
    expect(boton('Crear la primera regla')).toBeTruthy();
  });

  it('apaga una regla con el interruptor', async () => {
    await montar();
    api.activarRegla.mockResolvedValue({ ...REGLA, activa: false });
    el.querySelector<HTMLButtonElement>('button[role="switch"]')!.click();
    await listo();
    expect(api.activarRegla).toHaveBeenCalledWith('r1', false);
    expect(el.querySelector('button[role="switch"]')!.getAttribute('aria-checked')).toBe('false');
  });

  it('borrar pide confirmación en línea', async () => {
    await montar();
    api.borrarRegla.mockResolvedValue(undefined);
    boton('Borrar')!.click();
    fixture.detectChanges();
    expect(texto()).toContain('¿Borrar?');
    boton('Sí, borrar')!.click();
    await listo();
    expect(api.borrarRegla).toHaveBeenCalledWith('r1');
    expect(texto()).toContain('Todavía no hay reglas');
  });

  it('crear una regla: valida en llano y luego guarda el cuerpo del contrato', async () => {
    await montar();
    boton('Crear regla')!.click();
    await listo();
    expect(el.querySelector('form.editor')).toBeTruthy();

    // sin llenar nada, avisa qué falta
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(texto()).toContain('Elige la cuenta donde publicaron.');
    expect(texto()).toContain('Escribe al menos una palabra');
    expect(api.crearRegla).not.toHaveBeenCalled();

    el.querySelector<HTMLSelectElement>('select')!.value = 'c1';
    el.querySelector<HTMLSelectElement>('select')!.dispatchEvent(new Event('change'));
    await listo();
    const publicacion = el.querySelectorAll<HTMLSelectElement>('select')[1];
    publicacion.value = 'm1';
    publicacion.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    escribir('input[placeholder="catálogo, precio, info"]', 'catálogo');
    escribir('textarea[placeholder^="¡Te lo enviamos"]', 'Te escribimos por privado');
    escribir('textarea[placeholder^="Hola, gracias"]', 'Hola, aquí está el catálogo');
    escribir('input[placeholder="Ir a WhatsApp"]', 'Ir a WhatsApp');
    expect(texto()).toContain('Así se verá');
    expect(el.querySelector('.previa')?.textContent).toContain('CATÁLOGO');

    api.crearRegla.mockResolvedValue({ ...REGLA, id: 'r2' });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    const cuerpo = api.crearRegla.mock.calls[0]![0];
    expect(cuerpo).toMatchObject({
      cuenta_id: 'c1',
      alcance: 'PUBLICACION',
      publicacion_externa: 'm1',
      publicacion_titulo: 'Reel del 12/10',
      parametros: { palabras: ['catálogo'], modo: 'PALABRA_EXACTA', excluir: [] },
      variaciones: ['Te escribimos por privado'],
    });
    expect(cuerpo.acciones.map((a: { tipo: string }) => a.tipo)).toEqual(['RESPONDER_PUBLICO', 'ENVIAR_DM']);
    expect(texto()).toContain('La regla quedó creada.');
    expect(el.querySelector('form.editor')).toBeNull();
  });

  it('el simulador muestra el porqué de cada paso en palabras', async () => {
    await montar();
    boton('Cambiar')!.click();
    await listo();
    api.simularCompleto.mockResolvedValue({
      decisiones: [
        { paso: 'PALABRAS', resultado: 'NO_COINCIDE', motivo: 'SIN_COINCIDENCIA' },
        { paso: 'EXCLUSION', resultado: 'EXCLUIDO', motivo: 'EXCLUIDO' },
      ],
      por_cuenta: [],
      mensaje_directo: [],
    });
    escribir('#sim-texto', 'no quiero catálogo');
    boton('Probar')!.click();
    await listo();
    expect(api.simularCompleto).toHaveBeenCalledTimes(1);
    expect(texto()).toContain('No coincide');
    expect(texto()).toContain('Palabras que no se atienden');
    expect(texto()).toContain('Tenía una de las palabras que la regla pide no atender.');
  });

  it('si el guardado falla, lo dice sin trazas y deja el formulario', async () => {
    await montar();
    boton('Cambiar')!.click();
    await listo();
    api.cambiarRegla.mockRejectedValue(new FalloRedesAuto(409, null, 'Otra persona cambió esto mientras tanto.'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(el.querySelector('form [role="alert"]')?.textContent).toContain('Otra persona cambió esto');
    expect(el.querySelector('form.editor')).toBeTruthy();
  });
});
