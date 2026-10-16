import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { EventosStore } from '../../../core/eventos/eventos-store';
import { OpcionesCampana } from '../../../core/redes-auto/opciones-campana';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi, noContestaMensajes, propositoLegible } from '../../../core/redes-auto/redes-auto-api';
import { CuentasAuto } from './cuentas';
import { avisosDeCampana, FORMULARIO_VACIO, aCuerpo, validar } from './regla-modelo';
import { faltaDelProposito } from './proposito-cuenta';
import { SimuladorAuto } from './simulador';

const SIN_ELEGIR: CuentaAuto = { id: 'c1', red: 'instagram', usuario: 'escuela_renaser', estado: 'PAUSADA' };
const DE_EVENTO: CuentaAuto = {
  id: 'c2',
  red: 'instagram',
  usuario: 'paraisoderenaser',
  estado: 'ACTIVA',
  proposito: { tipo: 'EVENTO', campana_id: 'camp-a', campana_nombre: 'Taller de Lima', preguntas: [], valido: true },
};
const ARCHIVADA: CuentaAuto = {
  id: 'c3',
  red: 'facebook',
  usuario: 'Kelin',
  estado: 'ACTIVA',
  proposito: { tipo: 'EVENTO', campana_id: 'camp-b', campana_nombre: 'Retiro', preguntas: [], valido: false, motivo: 'La campaña «Retiro» está archivada.' },
};
const CAMPANAS = [
  { id: 'camp-a', nombre: 'Taller de Lima', codigo: 'k3m9x2ab', evento: 'Taller' },
  { id: 'camp-b', nombre: 'Retiro', codigo: 'p7q2c4dd', evento: 'Retiro' },
];

describe('propósito de la cuenta: palabras y reglas', () => {
  it('una cuenta sin elegir lo dice con claridad; una archivada, también', () => {
    expect(propositoLegible(SIN_ELEGIR)).toEqual({ texto: 'Sin elegir: no contesta mensajes', tono: 'aviso' });
    expect(propositoLegible(DE_EVENTO)).toEqual({ texto: 'Habla de «Taller de Lima»', tono: 'ok' });
    expect(propositoLegible(ARCHIVADA).texto).toBe('No contesta: La campaña «Retiro» está archivada');
    expect(propositoLegible(ARCHIVADA).tono).toBe('mal');
  });

  it('solo una cuenta con propósito válido contesta mensajes', () => {
    expect(noContestaMensajes(SIN_ELEGIR)).toBe(true);
    expect(noContestaMensajes(ARCHIVADA)).toBe(true);
    expect(noContestaMensajes({ ...SIN_ELEGIR, proposito: { tipo: 'NINGUNO', preguntas: [], valido: true } })).toBe(true);
    expect(noContestaMensajes(DE_EVENTO)).toBe(false);
  });

  it('para guardar: elegir qué hace, y la campaña si habla de un evento', () => {
    expect(faltaDelProposito('', '', '')).toContain('Elige qué hace');
    expect(faltaDelProposito('EVENTO', '', '')).toContain('Elige la campaña');
    expect(faltaDelProposito('EVENTO', 'camp-a', '')).toBeNull();
    expect(faltaDelProposito('HUMANO', '', '')).toBeNull();
    expect(faltaDelProposito('SOLO_ENLACE', '', 'x'.repeat(21))).toContain('hasta 20 letras');
    expect(faltaDelProposito('GENERICO', '', '', '  ')).toContain('Escribe qué hace');
    expect(faltaDelProposito('GENERICO', '', '', 'Asesoría', [{ pregunta: '¿Y?', respuesta: '' }])).toContain('pregunta y su respuesta');
    expect(faltaDelProposito('GENERICO', '', '', 'Asesoría', [{ pregunta: '', respuesta: '' }])).toBeNull();
  });

  it('el valor por defecto de una regla es «la campaña de cada cuenta»', () => {
    expect(FORMULARIO_VACIO.campanaModo).toBe('CUENTA');
    const base = { ...FORMULARIO_VACIO, palabras: 'info', mensaje: 'Hola', responderEnPublico: false };
    const cuerpo = aCuerpo({ ...base, campana: 'camp-a' });
    expect(cuerpo.campana_modo).toBe('CUENTA');
    expect(cuerpo.campana_id).toBeNull(); // una campaña vieja elegida antes no se cuela
    expect(aCuerpo({ ...base, campanaModo: 'EXPLICITA', campana: 'camp-a' })).toMatchObject({ campana_modo: 'EXPLICITA', campana_id: 'camp-a' });
    expect(validar({ ...base, alcance: 'TODAS', campanaModo: 'EXPLICITA' }).campana).toContain('Elige la campaña');
  });

  it('avisa cuando «la de la cuenta» no tiene campaña en alguna cuenta', () => {
    const f = { cuenta: '', campanaModo: 'CUENTA' as const, campana: '' };
    const avisos = avisosDeCampana(f, [SIN_ELEGIR, DE_EVENTO, ARCHIVADA], CAMPANAS);
    expect(avisos).toEqual([
      'En @escuela_renaser no hay campaña: la regla contestará sin ofrecer ningún evento.',
      'En @Kelin no hay campaña: la regla contestará sin ofrecer ningún evento.',
    ]);
    expect(avisosDeCampana({ ...f, cuenta: 'c2' }, [SIN_ELEGIR, DE_EVENTO], CAMPANAS)).toEqual([]);
  });

  it('avisa cuando la campaña elegida difiere de lo que hace alguna cuenta, y no cuando coincide', () => {
    const f = { cuenta: '', campanaModo: 'EXPLICITA' as const, campana: 'camp-b' };
    const avisos = avisosDeCampana(f, [DE_EVENTO, SIN_ELEGIR], CAMPANAS);
    expect(avisos[0]).toBe('@paraisoderenaser es de «Taller de Lima», pero esta regla ofrecerá «Retiro».');
    expect(avisos[1]).toBe('En @escuela_renaser esta regla ofrecerá «Retiro» aunque la cuenta todavía no tiene un propósito.');
    expect(avisosDeCampana({ ...f, campana: 'camp-a' }, [DE_EVENTO], CAMPANAS)).toEqual([]);
    expect(avisosDeCampana({ ...f, campanaModo: 'NINGUNA' }, [DE_EVENTO, SIN_ELEGIR], CAMPANAS)).toEqual([]);
  });
});

describe('CuentasAuto con propósito', () => {
  const api = { cuentas: vi.fn(), pausar: vi.fn(), reanudar: vi.fn(), desconectar: vi.fn(), cambiarProposito: vi.fn() };
  let fixture: ComponentFixture<CuentasAuto>;
  let el: HTMLElement;
  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const boton = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t) as HTMLButtonElement | undefined;

  async function montar(cuentas: CuentaAuto[]) {
    api.cuentas.mockResolvedValue(cuentas);
    TestBed.configureTestingModule({
      providers: [
        { provide: RedesAutoApi, useValue: api },
        { provide: OpcionesCampana, useValue: { deEventos: vi.fn().mockResolvedValue(CAMPANAS) } },
        { provide: EventosStore, useValue: { eventos: { value: signal([{ id: 'e1', nombre: 'Taller' }]) } } },
      ],
    });
    fixture = TestBed.createComponent(CuentasAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }

  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.resetTestingModule();
  });

  it('cada cuenta dice qué hace, y la que no eligió lo dice con claridad', async () => {
    await montar([SIN_ELEGIR, DE_EVENTO, ARCHIVADA]);
    expect(texto()).toContain('Sin elegir: no contesta mensajes');
    expect(texto()).toContain('Habla de «Taller de Lima»');
    expect(texto()).toContain('No contesta: La campaña «Retiro» está archivada');
  });

  it('encender una cuenta sin propósito avisa y no la enciende hasta confirmar', async () => {
    await montar([SIN_ELEGIR]);
    api.reanudar.mockResolvedValue({ ...SIN_ELEGIR, estado: 'ACTIVA' });
    el.querySelector<HTMLButtonElement>('button[aria-label="Cuenta @escuela_renaser"]')!.click();
    await listo();
    expect(api.reanudar).not.toHaveBeenCalled();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('todavía no sabe qué contestar');
    boton('Encender sin contestar mensajes')!.click();
    await listo();
    expect(api.reanudar).toHaveBeenCalledWith('c1');
  });

  it('una cuenta con propósito válido se enciende de una vez', async () => {
    await montar([{ ...DE_EVENTO, estado: 'PAUSADA' }]);
    api.reanudar.mockResolvedValue(DE_EVENTO);
    el.querySelector<HTMLButtonElement>('button[aria-label="Cuenta @paraisoderenaser"]')!.click();
    await listo();
    expect(api.reanudar).toHaveBeenCalledWith('c2');
  });

  it('el aviso lleva directo a elegir qué hace', async () => {
    await montar([SIN_ELEGIR]);
    el.querySelector<HTMLButtonElement>('button[aria-label="Cuenta @escuela_renaser"]')!.click();
    await listo();
    boton('Elegir qué hace')!.click();
    await listo();
    expect(el.querySelector('app-auto-proposito')).toBeTruthy();
    expect(texto()).not.toContain('todavía no sabe qué contestar');
  });

  it('elegir «Habla de un evento» pide la campaña y guarda; la tarjeta se actualiza', async () => {
    await montar([SIN_ELEGIR]);
    boton('Elegir')!.click();
    await listo();
    expect(texto()).toContain('¿Qué hace @escuela_renaser cuando alguien le escribe?');
    el.querySelector<HTMLInputElement>('input[type="radio"][value="EVENTO"]')!.click();
    await listo();
    expect(texto()).toContain('¿De qué campaña habla?');
    boton('Guardar')!.click();
    await listo();
    expect(api.cambiarProposito).not.toHaveBeenCalled();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Elige la campaña');

    const select = el.querySelector<HTMLSelectElement>('select')!;
    select.value = 'camp-a';
    select.dispatchEvent(new Event('change'));
    api.cambiarProposito.mockResolvedValue({ ...SIN_ELEGIR, proposito: DE_EVENTO.proposito });
    boton('Guardar')!.click();
    await listo();
    expect(api.cambiarProposito).toHaveBeenCalledWith('c1', { tipo: 'EVENTO', campana_id: 'camp-a', texto: null, boton: null, guia: null, preguntas: [] });
    expect(texto()).toContain('Habla de «Taller de Lima»');
    expect(el.querySelector('app-auto-proposito')).toBeNull();
  });

  it('«Responde con su propia guía» pide la guía, deja agregar preguntas y guarda solo las completas', async () => {
    await montar([SIN_ELEGIR]);
    boton('Elegir')!.click();
    await listo();
    el.querySelector<HTMLInputElement>('input[type="radio"][value="GENERICO"]')!.click();
    await listo();
    expect(texto()).toContain('2. La guía de la cuenta');
    boton('Guardar')!.click();
    await listo();
    expect(api.cambiarProposito).not.toHaveBeenCalled();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Escribe qué hace esta cuenta');

    const guia = el.querySelector<HTMLTextAreaElement>('textarea')!;
    guia.value = 'Asesoría para empresas. No vende entradas.';
    guia.dispatchEvent(new Event('input'));
    boton('Agregar una pregunta')!.click();
    await listo();
    const campos = el.querySelectorAll<HTMLInputElement | HTMLTextAreaElement>('input[aria-label="Pregunta 1"], textarea[aria-label="Respuesta 1"]');
    campos[0].value = '¿Atienden pymes?';
    campos[0].dispatchEvent(new Event('input'));
    boton('Guardar')!.click();
    await listo();
    expect(api.cambiarProposito).not.toHaveBeenCalled(); // falta la respuesta
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('pregunta y su respuesta');
    campos[1].value = 'Sí, de cualquier rubro.';
    campos[1].dispatchEvent(new Event('input'));
    boton('Agregar una pregunta')!.click(); // una vacía no se guarda
    await listo();
    api.cambiarProposito.mockResolvedValue({ ...SIN_ELEGIR, proposito: { tipo: 'GENERICO', guia: 'x', preguntas: [], valido: true } });
    boton('Quitar')!.click();
    await listo();
    boton('Guardar')!.click();
    await listo();
    expect(api.cambiarProposito).toHaveBeenCalledWith('c1', {
      tipo: 'GENERICO',
      campana_id: null,
      texto: null,
      boton: null,
      guia: 'Asesoría para empresas. No vende entradas.',
      preguntas: [],
    });
  });

  it('si el servidor no acepta el cambio, lo dice en llano y la tarjeta queda abierta', async () => {
    await montar([SIN_ELEGIR]);
    boton('Elegir')!.click();
    await listo();
    el.querySelector<HTMLInputElement>('input[type="radio"][value="HUMANO"]')!.click();
    await listo();
    api.cambiarProposito.mockRejectedValue(new FalloRedesAuto(422, null, 'Hay algo en el formulario que el sistema no aceptó.'));
    boton('Guardar')!.click();
    await listo();
    expect(texto()).toContain('Hay algo en el formulario');
    expect(el.querySelector('app-auto-proposito')).toBeTruthy();
  });
});

describe('SimuladorAuto por cuenta', () => {
  it('dice qué ofrecería cada cuenta y de dónde sale, y qué pasa con un mensaje sin regla', async () => {
    const api = {
      simularCompleto: vi.fn().mockResolvedValue({
        decisiones: [{ paso: 'DISPARADOR', resultado: 'COINCIDIO', motivo: 'Coincidió' }],
        por_cuenta: [
          { cuenta_id: 'c2', usuario: 'paraisoderenaser', red: 'instagram', proposito: 'EVENTO', ofrece: { codigo: 'k3m9x2ab', nombre: 'Taller de Lima', origen: 'CUENTA' }, aviso: null },
          { cuenta_id: 'c1', usuario: 'escuela_renaser', red: 'instagram', proposito: 'NINGUNO', ofrece: null, aviso: 'En @escuela_renaser no hay campaña: la regla contestará sin ofrecer ningún evento.' },
        ],
        mensaje_directo: [{ cuenta_id: 'c1', usuario: 'escuela_renaser', red: 'instagram', proposito: 'NINGUNO', que_hace: 'No contesta: la cuenta todavía no tiene un propósito elegido.', ofrece: null }],
      }),
    };
    TestBed.configureTestingModule({ providers: [{ provide: RedesAutoApi, useValue: api }] });
    const fixture = TestBed.createComponent(SimuladorAuto);
    fixture.componentRef.setInput('regla', { id: 'r1' });
    fixture.componentRef.setInput('tipo', 'mensaje');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const campo = el.querySelector<HTMLInputElement>('#sim-texto')!;
    campo.value = 'hola';
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Probar')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    const t = el.textContent!.replace(/\s+/g, ' ');
    expect(t).toContain('En @paraisoderenaser esto ofrecería «Taller de Lima» (de la cuenta)');
    expect(t).toContain('En @escuela_renaser no ofrecería ninguna campaña');
    expect(t).toContain('En @escuela_renaser no hay campaña: la regla contestará sin ofrecer ningún evento.');
    expect(t).toContain('Si alguien escribe y ninguna regla lo atiende');
    expect(t).toContain('@escuela_renaser: No contesta: la cuenta todavía no tiene un propósito elegido.');
  });
});
