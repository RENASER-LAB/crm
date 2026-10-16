import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CuentaAuto, FalloRedesAuto, OpcionesConexion, RedesAutoApi } from '../../../core/redes-auto/redes-auto-api';
import { CuentasAuto } from './cuentas';

const IG: CuentaAuto = { id: 'c1', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA' };
const FB: CuentaAuto = { id: 'c2', red: 'facebook', usuario: 'Renaser Consulting', estado: 'REQUIERE_RECONEXION' };
const TT: CuentaAuto = { id: 'c3', red: 'tiktok', usuario: 'renaser.pe', estado: 'PAUSADA', modo_prueba: true };

describe('CuentasAuto', () => {
  const api = { cuentas: vi.fn(), pausar: vi.fn(), reanudar: vi.fn(), desconectar: vi.fn(), opcionesDeConexion: vi.fn(), conectarCuenta: vi.fn(), importarConversaciones: vi.fn() };
  let fixture: ComponentFixture<CuentasAuto>;
  let el: HTMLElement;

  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };
  async function montar() {
    TestBed.configureTestingModule({
      providers: [{ provide: RedesAutoApi, useValue: api }],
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

  const OPCIONES_IG: OpcionesConexion = {
    tokenDelServidor: true,
    usaTokenDelServidor: true,
    aviso: null,
    cuentas: [{ idExterno: '1784', usuario: 'renaser_ig', pagina: 'Renaser Consulting', conectada: false }],
  };
  const OPCIONES_FB: OpcionesConexion = {
    ...OPCIONES_IG,
    cuentas: [
      { idExterno: '10', usuario: 'Renaser Consulting', pagina: 'Renaser Consulting', conectada: true },
      { idExterno: '11', usuario: 'Escuela Renaser', pagina: 'Escuela Renaser', conectada: false },
    ],
  };
  const SIN_TOKEN: OpcionesConexion = {
    tokenDelServidor: false,
    usaTokenDelServidor: false,
    aviso: 'El servidor no tiene un token de Meta configurado. Pega el token de System User.',
    cuentas: [],
  };
  const escribir = (selector: string, valor: string) => {
    const campo = el.querySelector<HTMLInputElement>(selector)!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  it('hay un solo «Conectar»: sin botones de OAuth ni «Ya tengo la clave»', async () => {
    await montar();
    expect(boton('Conectar')).toBeTruthy();
    expect(texto()).not.toContain('Conectar Instagram');
    expect(texto()).not.toContain('Conectar Facebook');
    expect(texto()).not.toContain('Ya tengo la clave');
  });

  it('con el token del servidor lista las cuentas sin pedir nada y conecta la única de Instagram sin pegar clave', async () => {
    await montar();
    api.opcionesDeConexion.mockResolvedValue(OPCIONES_IG);
    api.conectarCuenta.mockResolvedValue({ id: 'c9', red: 'instagram', usuario: 'renaser_ig', estado: 'PAUSADA' });
    boton('Conectar')!.click();
    await listo();

    expect(api.opcionesDeConexion).toHaveBeenCalledWith('instagram', undefined);
    expect(texto()).toContain('@renaser_ig');
    expect(texto()).toContain('Página Renaser Consulting');
    expect(el.querySelector('input[type="password"]')).toBeNull(); // no pide pegar nada
    expect(texto()).toContain('Usar otra clave');

    boton('Conectar la cuenta')!.click(); // ya viene elegida: es la única
    await listo();
    expect(api.conectarCuenta).toHaveBeenCalledWith('instagram', '1784', undefined);
    expect(texto()).toContain('@renaser_ig quedó conectada. Enciéndela cuando esté lista.');
    expect(texto()).not.toContain('Elige la cuenta');
  });

  it('Facebook usa el mismo flujo: elige entre las Páginas y la ya conectada no se puede elegir', async () => {
    await montar();
    api.opcionesDeConexion.mockResolvedValue(OPCIONES_IG);
    boton('Conectar')!.click();
    await listo();
    api.opcionesDeConexion.mockResolvedValue(OPCIONES_FB);
    boton('Facebook y Messenger')!.click();
    await listo();

    expect(api.opcionesDeConexion).toHaveBeenLastCalledWith('facebook', undefined);
    const radios = [...el.querySelectorAll<HTMLInputElement>('input[type="radio"]')];
    expect(radios.map((r) => r.disabled)).toEqual([true, false]);
    expect(texto()).toContain('Ya está conectada');
    expect(radios[1].checked).toBe(true); // la única libre viene elegida
    expect(boton('Conectar la cuenta')!.disabled).toBe(false);
  });

  it('sin token en el servidor lo dice en llano y pide pegar uno; con el pegado lista y conecta', async () => {
    await montar();
    api.opcionesDeConexion.mockResolvedValueOnce(SIN_TOKEN);
    boton('Conectar')!.click();
    await listo();
    expect(texto()).toContain('El servidor no tiene un token de Meta configurado');
    expect(el.querySelector('input[type="password"]')).not.toBeNull();

    api.opcionesDeConexion.mockResolvedValueOnce({ ...OPCIONES_IG, tokenDelServidor: false, usaTokenDelServidor: false });
    escribir('input[type="password"]', 'EAAB-token-de-system-user');
    boton('Ver las cuentas')!.click();
    await listo();
    expect(api.opcionesDeConexion).toHaveBeenLastCalledWith('instagram', 'EAAB-token-de-system-user');

    api.conectarCuenta.mockResolvedValue({ id: 'c9', red: 'instagram', usuario: 'renaser_ig', estado: 'PAUSADA' });
    boton('Conectar la cuenta')!.click();
    await listo();
    expect(api.conectarCuenta).toHaveBeenCalledWith('instagram', '1784', 'EAAB-token-de-system-user');
  });

  it('«Usar otra clave» muestra el campo aunque el servidor tenga token; un aviso del servidor también lo muestra', async () => {
    await montar();
    api.opcionesDeConexion.mockResolvedValue(OPCIONES_IG);
    boton('Conectar')!.click();
    await listo();
    boton('Usar otra clave')!.click();
    fixture.detectChanges();
    expect(el.querySelector('input[type="password"]')).not.toBeNull();

    TestBed.resetTestingModule();
    api.opcionesDeConexion.mockResolvedValue({
      tokenDelServidor: true,
      usaTokenDelServidor: true,
      aviso: 'El token que tiene el servidor no tiene permiso para contestar mensajes (falta instagram_manage_messages). Pega el token de System User con permisos de mensajería.',
      cuentas: [],
    });
    await montar();
    boton('Conectar')!.click();
    await listo();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('falta instagram_manage_messages');
    expect(el.querySelector('input[type="password"]')).not.toBeNull();
  });

  it('«Volver a conectar» abre el mismo flujo en la red de esa cuenta', async () => {
    await montar();
    api.opcionesDeConexion.mockResolvedValue(OPCIONES_FB);
    boton('Volver a conectar')!.click();
    await listo();
    expect(api.opcionesDeConexion).toHaveBeenCalledWith('facebook', undefined);
  });

  it('si no se pudo conectar, lo dice en la misma tarjeta y no la cierra', async () => {
    await montar();
    api.opcionesDeConexion.mockResolvedValue(OPCIONES_IG);
    api.conectarCuenta.mockRejectedValue(new FalloRedesAuto(503, null, 'El servicio de redes no responde ahora mismo.'));
    boton('Conectar')!.click();
    await listo();
    boton('Conectar la cuenta')!.click();
    await listo();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('El servicio de redes no responde');
    expect(texto()).toContain('Elige la cuenta');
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

  describe('Traer conversaciones recientes', () => {
    const traer = (usuario: string) => el.querySelector<HTMLButtonElement>(`button[aria-label="Traer conversaciones recientes de @${usuario}"]`)!;

    it('cada cuenta tiene su botón, también la apagada; la que pide volver a conectar no', async () => {
      await montar();
      expect(traer('renaser')).toBeTruthy();
      expect(traer('renaser.pe')).toBeTruthy(); // apagada: solo lee, sirve igual
      expect(el.querySelectorAll('button.traer').length).toBe(2);
      expect(texto()).toContain('Traer conversaciones recientes');
    });

    it('trae las conversaciones de una cuenta apagada y dice cuántas, sin encenderla', async () => {
      await montar();
      let resolver!: (r: unknown) => void;
      api.importarConversaciones.mockReturnValue(new Promise((r) => (resolver = r)));
      traer('renaser.pe').click();
      fixture.detectChanges();
      expect(api.importarConversaciones).toHaveBeenCalledWith('c3');
      expect(traer('renaser.pe').disabled).toBe(true);
      expect(texto()).toContain('Trayendo…');
      resolver({ estado: 'OK', conversaciones: 2, mensajesNuevos: 5, mensajesRepetidos: 0, aviso: null });
      await listo();
      expect(texto()).toContain('Se trajeron 5 mensajes de 2 conversaciones de @renaser.pe. Ya están en la Bandeja, marcados como importados.');
      expect(texto()).toContain('Conversaciones: se trajeron 5 mensajes de 2 conversaciones.');
      expect(api.pausar).not.toHaveBeenCalled();
      expect(api.reanudar).not.toHaveBeenCalled();
      expect(el.querySelector('button[aria-label="Cuenta @renaser.pe"]')!.getAttribute('aria-checked')).toBe('false');
    });

    it('si no hay nada nuevo lo dice: importar dos veces no duplica', async () => {
      await montar();
      api.importarConversaciones.mockResolvedValue({ estado: 'OK', conversaciones: 0, mensajesNuevos: 0, mensajesRepetidos: 5, aviso: null });
      traer('renaser').click();
      await listo();
      expect(texto()).toContain('No hay mensajes nuevos de @renaser: ya estaban en la Bandeja.');
    });

    it('un error de Meta se enseña como el aviso en lenguaje simple', async () => {
      await montar();
      api.importarConversaciones.mockResolvedValue({
        estado: 'ERROR', conversaciones: 0, mensajesNuevos: 0, mensajesRepetidos: 0,
        aviso: 'En Instagram, activa «Permitir acceso a los mensajes».',
      });
      traer('renaser').click();
      await listo();
      const alerta = el.querySelector('p.mensaje[role="alert"]')!;
      expect(alerta.textContent).toContain('Permitir acceso a los mensajes');
      expect(texto()).toContain('No se pudieron traer las conversaciones.');
    });

    it('repetir enseguida: avisa que espere, sin marcar la cuenta como fallida', async () => {
      await montar();
      api.importarConversaciones.mockResolvedValue({
        estado: 'ESPERA', conversaciones: 0, mensajesNuevos: 0, mensajesRepetidos: 0,
        aviso: 'Ya se trajeron las conversaciones hace un momento. Espera unos minutos.',
      });
      traer('renaser').click();
      await listo();
      expect(texto()).toContain('Espera unos minutos');
      expect(texto()).not.toContain('No se pudieron traer las conversaciones.');
    });

    it('si el servicio no responde, lo dice en llano', async () => {
      await montar();
      api.importarConversaciones.mockRejectedValue(new FalloRedesAuto(503, null, 'El servicio de redes no responde ahora mismo.'));
      traer('renaser').click();
      await listo();
      expect(el.querySelector('[role="alert"]')?.textContent).toContain('No pudimos traer las conversaciones de @renaser. El servicio de redes no responde');
    });

    it('enseña el aviso de la importación automática (la que corre sola al conectar) si falló', async () => {
      api.cuentas.mockResolvedValue([
        { ...IG, historial: { estado: 'ERROR', conversaciones: 0, mensajes: 0, aviso: 'Falta un permiso para leer mensajes.' } },
      ]);
      await montar();
      expect(el.querySelector('.historial[data-estado="ERROR"]')?.textContent).toContain('Falta un permiso para leer mensajes.');
    });
  });
});
