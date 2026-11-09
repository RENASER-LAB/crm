import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Numero } from '../../core/numeros/numeros-api';
import { ErrorRegistro, RegistroIntegrado } from '../../core/numeros/registro-integrado';
import { NumerosWhatsapp, cambiosDe, erroresDeNumero } from './numeros-whatsapp';

const BASE = '/api/admin/numeros-whatsapp';
const renaser: Numero = {
  id: 'n1', nombre: 'Renaser', numeroVisible: '51900000001', proposito: 'EVENTOS', bienvenida: null, guia: null,
  estado: 'ACTIVO', principal: true, coexistencia: false, ultimoAviso: '2026-10-29T15:00:00Z', revision: 3,
};
const kelin: Numero = {
  id: 'n2', nombre: 'Kelin Merma', numeroVisible: '51969485100', proposito: 'MARCA', bienvenida: 'Hola', guia: 'Somos Kelin',
  estado: 'POR_CONECTAR', principal: false, coexistencia: true, ultimoAviso: null, revision: 1,
};

describe('NumerosWhatsapp · Ajustes → Números de WhatsApp (spec 025, AC-12/14/17)', () => {
  let f: ComponentFixture<NumerosWhatsapp>;
  let http: HttpTestingController;
  const registro = { iniciar: vi.fn() };
  const el = () => f.nativeElement as HTMLElement;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  const botones = () => [...el().querySelectorAll<HTMLButtonElement>('button')];
  const boton = (texto: string, dentro: ParentNode = el()) =>
    [...dentro.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(texto))!;
  const tarjeta = (i: number) => el().querySelectorAll<HTMLElement>('li.numero')[i];

  async function abrir(lista: Numero[] = [renaser, kelin]) {
    f = TestBed.createComponent(NumerosWhatsapp);
    f.detectChanges();
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush(lista);
    await paso();
  }

  beforeEach(() => {
    registro.iniciar.mockReset();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: RegistroIntegrado, useValue: registro }],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('muestra cada número con nombre, número formateado, propósito, estado y marcas, sin token', async () => {
    await abrir();
    expect(tarjeta(0).textContent).toContain('Renaser');
    expect(tarjeta(0).textContent).toContain('+51 900 000 001');
    expect(tarjeta(0).textContent).toContain('Eventos');
    expect(tarjeta(0).textContent).toContain('Activo');
    expect(tarjeta(0).textContent).toContain('Principal');
    expect(tarjeta(1).textContent).toContain('+51 969 485 100');
    expect(tarjeta(1).textContent).toContain('Marca');
    expect(tarjeta(1).textContent).toContain('Por conectar');
    expect(tarjeta(1).textContent).toContain('En coexistencia');
    expect(tarjeta(1).textContent).toContain('Todavía no ha recibido avisos');
    expect(el().textContent?.toLowerCase()).not.toMatch(/token\s*[:=]|bearer|eaa[a-z0-9]{8}/);
  });

  it('dice si el bot no responde y deja reintentar', async () => {
    f = TestBed.createComponent(NumerosWhatsapp);
    f.detectChanges();
    await paso();
    http.expectOne(BASE).flush({ code: 'bot_no_disponible' }, { status: 503, statusText: 'x' });
    await paso();
    expect(el().textContent).toContain('El bot no responde');
    boton('Reintentar').click();
    await paso();
    http.expectOne(BASE).flush([]);
    await paso();
    expect(el().textContent).toContain('Todavía no hay números conectados');
  });

  it('«Comprobar conexión» muestra cada punto en verde o rojo con lo que falta (AC-14)', async () => {
    await abrir();
    boton('Comprobar conexión', tarjeta(1)).click();
    await paso();
    http.expectOne({ method: 'POST', url: `${BASE}/n2/comprobar` }).flush({
      listo: false,
      puntos: [
        { clave: 'token', ok: true, detalle: '' },
        { clave: 'app_suscrita', ok: false, detalle: 'La app no está suscrita a la cuenta.' },
        { clave: 'plantillas', ok: false, detalle: 'Falta la plantilla pase_qr.' },
      ],
    });
    await paso();
    const puntos = [...tarjeta(1).querySelectorAll('.puntos li')];
    expect(puntos.map((p) => p.getAttribute('data-ok'))).toEqual(['true', 'false', 'false']);
    expect(puntos[1].textContent).toContain('La app no está suscrita a la cuenta.');
    expect(puntos[2].textContent).toContain('Falta la plantilla pase_qr.');
    expect(tarjeta(1).textContent).toContain('Falta algo para que conteste');
  });

  it('Pausar manda If-Match con la revisión y recarga; Reanudar sale en uno pausado', async () => {
    await abrir();
    expect(boton('Reanudar', tarjeta(0))).toBeUndefined();
    boton('Pausar', tarjeta(0)).click();
    await paso();
    const req = http.expectOne({ method: 'PATCH', url: `${BASE}/n1` });
    expect(req.request.headers.get('If-Match')).toBe('3');
    expect(req.request.body).toEqual({ estado: 'PAUSADO' });
    req.flush({ ...renaser, estado: 'PAUSADO', revision: 4 });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([{ ...renaser, estado: 'PAUSADO', revision: 4 }, kelin]);
    await paso();
    expect(tarjeta(0).textContent).toContain('Pausado');
    expect(boton('Reanudar', tarjeta(0))).toBeDefined();
    expect(el().textContent).toContain('Número pausado');
  });

  it('un 409 de revisión recarga la lista y avisa', async () => {
    await abrir();
    boton('Pausar', tarjeta(0)).click();
    await paso();
    http.expectOne({ method: 'PATCH', url: `${BASE}/n1` }).flush({ code: 'revision_desactualizada' }, { status: 409, statusText: 'x' });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([{ ...renaser, revision: 9 }, kelin]);
    await paso();
    expect(el().textContent).toContain('Alguien más cambió este número');
  });

  it('editar: un número de marca sin guía no se guarda; con guía manda solo lo que cambió', async () => {
    await abrir();
    boton('Editar', tarjeta(0)).click();
    await paso();
    const form = tarjeta(0).querySelector('form')!;
    const select = form.querySelector<HTMLSelectElement>('select[name=proposito]')!;
    select.value = 'MARCA';
    select.dispatchEvent(new Event('change'));
    await paso();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await paso();
    expect(el().textContent).toContain('necesita su guía');

    const guia = form.querySelector<HTMLTextAreaElement>('textarea[name=guia]')!;
    guia.value = 'Somos Renaser, una escuela.';
    guia.dispatchEvent(new Event('input'));
    const numero = form.querySelector<HTMLInputElement>('input[name=numero]')!;
    numero.value = '+51 900 000 002';
    numero.dispatchEvent(new Event('input'));
    await paso();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await paso();
    const req = http.expectOne({ method: 'PATCH', url: `${BASE}/n1` });
    expect(req.request.body).toEqual({ numeroVisible: '51900000002', proposito: 'MARCA', guia: 'Somos Renaser, una escuela.' });
    req.flush({ ...renaser });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([renaser, kelin]);
    await paso();
    expect(el().textContent).toContain('Cambios guardados');
  });

  it('conectar con la ventana de Meta: manda code y waba al CRM con Idempotency-Key y recarga (AC-17)', async () => {
    await abrir([renaser]);
    registro.iniciar.mockResolvedValue({ code: 'codigo-largo', wabaId: '123456', phoneNumberId: '987654' });
    boton('Conectar número').click();
    await paso();
    http.expectOne(`${BASE}/registro-integrado`).flush({ habilitado: true, appId: '1', configId: '2' });
    await paso();
    const req = http.expectOne({ method: 'POST', url: `${BASE}/conectar` });
    expect(req.request.body).toEqual({ code: 'codigo-largo', wabaId: '123456', phoneNumberId: '987654' });
    expect(req.request.headers.get('Idempotency-Key')).toBeTruthy();
    req.flush(kelin, { status: 201, statusText: 'Created' });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([renaser, kelin]);
    await paso();
    expect(el().textContent).toContain('Se conectó Kelin Merma');
    expect(el().textContent).not.toContain('codigo-largo');
  });

  it('si falta configuración muestra qué falta y no abre la ventana', async () => {
    await abrir([renaser]);
    boton('Conectar número').click();
    await paso();
    http.expectOne(`${BASE}/registro-integrado`).flush({ habilitado: false, appId: '1' });
    await paso();
    expect(registro.iniciar).not.toHaveBeenCalled();
    expect(el().textContent).toContain('falta la configuración del registro integrado (config_id)');
  });

  it('cancelar en Meta no es un error rojo; un permiso inválido se explica y no se crea nada', async () => {
    await abrir([renaser]);
    registro.iniciar.mockRejectedValueOnce(new ErrorRegistro('Cerraste la ventana de Meta antes de terminar. No se conectó nada.', true));
    boton('Conectar número').click();
    await paso();
    http.expectOne(`${BASE}/registro-integrado`).flush({ habilitado: true, appId: '1', configId: '2' });
    await paso();
    expect(el().textContent).toContain('Cerraste la ventana');
    expect(el().querySelector('.aviso.malo')).toBeNull();

    registro.iniciar.mockResolvedValueOnce({ code: 'vencido-123', wabaId: '123456' });
    boton('Conectar número').click();
    await paso();
    http.expectOne(`${BASE}/registro-integrado`).flush({ habilitado: true, appId: '1', configId: '2' });
    await paso();
    http.expectOne(`${BASE}/conectar`).flush({ code: 'code_invalido' }, { status: 422, statusText: 'x' });
    await paso();
    expect(el().textContent).toContain('Meta no aceptó el permiso');
    expect(el().textContent).not.toContain('Reintentar la conexión');
  });

  it('si se pierde la respuesta de conectar, «Reintentar la conexión» manda la MISMA clave', async () => {
    await abrir([renaser]);
    registro.iniciar.mockResolvedValue({ code: 'codigo-largo', wabaId: '123456' });
    boton('Conectar número').click();
    await paso();
    http.expectOne(`${BASE}/registro-integrado`).flush({ habilitado: true, appId: '1', configId: '2' });
    await paso();
    const primera = http.expectOne(`${BASE}/conectar`);
    const clave = primera.request.headers.get('Idempotency-Key');
    primera.error(new ProgressEvent('error'), { status: 0 });
    await paso();
    boton('Reintentar la conexión').click();
    await paso();
    const segunda = http.expectOne(`${BASE}/conectar`);
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(clave);
    segunda.flush(kelin, { status: 201, statusText: 'Created' });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([renaser, kelin]);
    await paso();
    expect(botones().some((b) => b.textContent?.includes('Reintentar la conexión'))).toBe(false);
  });
});

describe('validación y cambios de un número', () => {
  const base = { nombre: 'Kelin', numeroVisible: '51969485100', proposito: 'EVENTOS' as const, bienvenida: '', guia: '' };
  it('valida nombre, número y guía de marca', () => {
    expect(erroresDeNumero(base)).toEqual([]);
    expect(erroresDeNumero({ ...base, nombre: ' ' })).toHaveLength(1);
    expect(erroresDeNumero({ ...base, numeroVisible: '123' })[0]).toContain('8 a 15 dígitos');
    expect(erroresDeNumero({ ...base, proposito: 'MARCA' })[0]).toContain('guía');
  });
  it('cambiosDe solo manda lo distinto y vacía con null', () => {
    expect(cambiosDe(kelin, { nombre: 'Kelin Merma', numeroVisible: '+51 969 485 100', proposito: 'MARCA', bienvenida: 'Hola', guia: 'Somos Kelin' })).toEqual({});
    expect(cambiosDe(kelin, { nombre: 'Kelin Merma', numeroVisible: '51969485100', proposito: 'MARCA', bienvenida: '', guia: 'Somos Kelin' })).toEqual({ bienvenida: null });
  });
});
