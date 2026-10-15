import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { IR_A_URL } from '../../../core/redes/tiktok-api';
import { CuentaAuto, FalloRedesAuto, RedesAutoApi } from '../../../core/redes-auto/redes-auto-api';
import { CuentasAuto } from './cuentas';

const IG: CuentaAuto = { id: 'c1', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA' };
const FB: CuentaAuto = { id: 'c2', red: 'facebook', usuario: 'Renaser Consulting', estado: 'REQUIERE_RECONEXION' };
const TT: CuentaAuto = { id: 'c3', red: 'tiktok', usuario: 'renaser.pe', estado: 'PAUSADA', modo_prueba: true };

describe('CuentasAuto', () => {
  const api = { cuentas: vi.fn(), pausar: vi.fn(), reanudar: vi.fn(), desconectar: vi.fn(), iniciarConexion: vi.fn() };
  const asignar = vi.fn();
  let fixture: ComponentFixture<CuentasAuto>;
  let el: HTMLElement;

  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };
  async function montar() {
    TestBed.configureTestingModule({
      providers: [
        { provide: RedesAutoApi, useValue: api },
        { provide: IR_A_URL, useValue: asignar },
      ],
    });
    fixture = TestBed.createComponent(CuentasAuto);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const boton = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t) as HTMLButtonElement | undefined;

  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.resetTestingModule();
    api.cuentas.mockResolvedValue([IG, FB, TT]);
  });

  it('lista cada cuenta con su estado en palabras', async () => {
    await montar();
    expect(texto()).toContain('@renaser');
    expect(texto()).toContain('Funciona');
    expect(texto()).toContain('Pide volver a conectarla');
    expect(texto()).toContain('Apagada');
    expect(texto()).toContain('Solo responde al equipo');
    expect(texto()).toContain('TikTok solo entrega el enlace a WhatsApp');
  });

  it('el interruptor es accesible: rol, estado y nombre de la cuenta', async () => {
    await montar();
    const sw = el.querySelector<HTMLButtonElement>('button[role="switch"][aria-label="Cuenta @renaser"]')!;
    expect(sw.getAttribute('aria-checked')).toBe('true');
    expect(sw.textContent).toContain('Encendida');
    // la que pide reconexión no tiene interruptor, tiene «Volver a conectar»
    expect(el.querySelectorAll('button[role="switch"]').length).toBe(2);
    expect(boton('Volver a conectar')).toBeTruthy();
  });

  it('apaga una cuenta y lo dice; mientras tanto el texto cambia al instante', async () => {
    await montar();
    let resolver!: (c: CuentaAuto) => void;
    api.pausar.mockReturnValue(new Promise<CuentaAuto>((r) => (resolver = r)));
    el.querySelector<HTMLButtonElement>('button[aria-label="Cuenta @renaser"]')!.click();
    fixture.detectChanges();
    expect(api.pausar).toHaveBeenCalledWith('c1');
    expect(texto()).toContain('Apagando…');
    resolver({ ...IG, estado: 'PAUSADA' });
    await listo();
    expect(texto()).toContain('@renaser quedó apagada: no responderá a nadie.');
    expect(el.querySelector('button[aria-label="Cuenta @renaser"]')!.getAttribute('aria-checked')).toBe('false');
  });

  it('enciende una cuenta apagada', async () => {
    await montar();
    api.reanudar.mockResolvedValue({ ...TT, estado: 'ACTIVA' });
    el.querySelector<HTMLButtonElement>('button[aria-label="Cuenta @renaser.pe"]')!.click();
    await listo();
    expect(api.reanudar).toHaveBeenCalledWith('c3');
    expect(texto()).toContain('@renaser.pe quedó encendida.');
  });

  it('si no se pudo cambiar, avisa en llano y deja la cuenta como estaba', async () => {
    await montar();
    api.pausar.mockRejectedValue(new FalloRedesAuto(503, null, 'El servicio de redes no responde ahora mismo.'));
    el.querySelector<HTMLButtonElement>('button[aria-label="Cuenta @renaser"]')!.click();
    await listo();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No pudimos cambiar @renaser');
    expect(el.querySelector('button[aria-label="Cuenta @renaser"]')!.getAttribute('aria-checked')).toBe('true');
  });

  it('desconectar pide confirmación en la misma pantalla, sin confirm() del navegador', async () => {
    await montar();
    const confirmar = vi.spyOn(window, 'confirm');
    api.desconectar.mockResolvedValue(undefined);
    boton('Desconectar')!.click();
    fixture.detectChanges();
    expect(texto()).toContain('¿Desconectar?');
    expect(api.desconectar).not.toHaveBeenCalled();
    boton('Sí, desconectar')!.click();
    await listo();
    expect(api.desconectar).toHaveBeenCalledWith('c1');
    expect(texto()).not.toContain('@renaser quedó apagada');
    expect(texto()).toContain('@renaser quedó desconectada.');
    expect(confirmar).not.toHaveBeenCalled();
  });

  it('conectar Instagram pide la dirección al CRM y va a ella', async () => {
    await montar();
    api.iniciarConexion.mockResolvedValue({ url: 'https://www.instagram.com/oauth/authorize?x=1' });
    boton('Conectar Instagram')!.click();
    await listo();
    expect(api.iniciarConexion).toHaveBeenCalledWith('instagram');
    expect(asignar).toHaveBeenCalledWith('https://www.instagram.com/oauth/authorize?x=1');
  });

  it('sin cuentas explica qué hacer; con error deja reintentar', async () => {
    api.cuentas.mockResolvedValue([]);
    await montar();
    expect(texto()).toContain('Todavía no hay cuentas conectadas');
  });

  it('si el CRM no responde, lo dice y ofrece reintentar', async () => {
    api.cuentas.mockRejectedValue(new FalloRedesAuto(0, null, 'No hay conexión.'));
    await montar();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No hay conexión.');
    api.cuentas.mockResolvedValue([IG]);
    boton('Reintentar')!.click();
    await listo();
    expect(texto()).toContain('@renaser');
  });
});
