import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Numero } from '../../core/numeros/numeros-api';
import { ErrorRegistro, RegistroIntegrado } from '../../core/numeros/registro-integrado';
import { GUIAS_POR_PROPOSITO } from './guias-por-proposito';
import { NumerosWhatsapp, cambiosDe, erroresDeNumero } from './numeros-whatsapp';

const BASE = '/api/admin/numeros-whatsapp';
const renaser: Numero = {
  id: 'n1', nombre: 'Renaser', numeroVisible: '51900000001', proposito: 'EVENTOS', bienvenida: null, guia: null,
  estado: 'ACTIVO', principal: true, coexistencia: false, ultimoAviso: '2026-10-29T15:00:00Z', revision: 3,
};
const kelin: Numero = {
  id: 'n2', nombre: 'Kelin Merma', numeroVisible: '51969485100', proposito: 'VENTAS', bienvenida: 'Hola', guia: 'Somos Kelin',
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

  const MARCAS = [
    { id: 'm1', nombre: 'Marca Uno', slug: 'uno', iniciales: 'U', color: '#0f766e', archivada: false, cuentas: 1 },
    { id: 'm2', nombre: 'Marca Dos', slug: 'dos', iniciales: 'D', color: '#0f766e', archivada: false, cuentas: 0 },
    { id: 'm3', nombre: 'Marca Vieja', slug: 'vieja', iniciales: 'V', color: '#0f766e', archivada: true, cuentas: 0 },
  ];
  const cuentas = (asignadas: Record<string, [string, string]> = { n2: ['m1', 'Marca Uno'] }) => ({
    sincronizacionHabilitada: true, whatsappDisponible: true, permisosFaltantes: [],
    cuentas: Object.entries(asignadas).map(([id, [marcaId, marcaNombre]]) => ({
      tipo: 'whatsapp', id, nombre: id, marcaId, marcaNombre, sinAsignar: false, estado: 'ACTIVA', compartida: false,
    })),
  });

  async function abrir(lista: Numero[] = [renaser, kelin], marcas: unknown[] = MARCAS, asignadas?: Record<string, [string, string]>) {
    f = TestBed.createComponent(NumerosWhatsapp);
    f.detectChanges();
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush(lista);
    http.expectOne({ method: 'GET', url: '/api/admin/marcas' }).flush(marcas);
    http.expectOne({ method: 'GET', url: '/api/admin/cuentas-meta' }).flush(cuentas(asignadas));
    await paso();
  }

  beforeEach(() => {
    registro.iniciar.mockReset();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: RegistroIntegrado, useValue: registro }],
    });
    http = TestBed.inject(HttpTestingController);
  });
  // El estado del modelo (spec 041) lo pide el componente aparte y no es lo que se prueba aquí.
  afterEach(() => {
    http.match('/api/admin/agente/estado').forEach((r) => r.flush({ listo: false }));
    http.verify();
  });

  it('muestra cada número con nombre, número formateado, propósito, estado y marcas, sin token', async () => {
    await abrir();
    expect(tarjeta(0).textContent).toContain('Renaser');
    expect(tarjeta(0).textContent).toContain('+51 900 000 001');
    expect(tarjeta(0).textContent).toContain('Eventos');
    expect(tarjeta(0).textContent).toContain('Activo');
    expect(tarjeta(0).textContent).toContain('Principal');
    expect(tarjeta(1).textContent).toContain('+51 969 485 100');
    expect(tarjeta(1).textContent).toContain('Ventas');
    expect(tarjeta(1).textContent).toContain('Marca Uno');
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
    http.expectOne('/api/admin/marcas').flush([]);
    http.expectOne('/api/admin/cuentas-meta').flush(cuentas());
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
    select.value = 'VENTAS';
    select.dispatchEvent(new Event('change'));
    await paso();
    // El propósito ofrece su guía sugerida (la guía estaba vacía); la borramos para ver el error de guía obligatoria.
    const guia0 = form.querySelector<HTMLTextAreaElement>('textarea[name=guia]')!;
    expect(guia0.value).toBe(GUIAS_POR_PROPOSITO.VENTAS);
    guia0.value = '';
    guia0.dispatchEvent(new Event('input'));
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
    expect(req.request.body).toEqual({ numeroVisible: '51900000002', proposito: 'VENTAS', guia: 'Somos Renaser, una escuela.' });
    req.flush({ ...renaser });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([renaser, kelin]);
    await paso();
    expect(el().textContent).toContain('Cambios guardados');
  });

  it('el selector de marca asigna con PUT a la cuenta de WhatsApp y solo ofrece marcas vigentes (spec 038)', async () => {
    await abrir();
    boton('Editar', tarjeta(0)).click();
    await paso();
    const form = tarjeta(0).querySelector('form')!;
    const marca = form.querySelector<HTMLSelectElement>('select[name=marca]')!;
    expect([...marca.options].map((o) => o.textContent?.trim())).toEqual(['Sin marca', 'Marca Uno', 'Marca Dos']);
    marca.value = 'm2';
    marca.dispatchEvent(new Event('change'));
    await paso();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await paso();
    const put = http.expectOne({ method: 'PUT', url: '/api/admin/cuentas-meta/whatsapp/n1/marca' });
    expect(put.request.body).toEqual({ marcaId: 'm2' });
    put.flush(null, { status: 204, statusText: 'No Content' });
    await paso();
    // Solo cambió la marca: no hay PATCH del número. Se vuelve a leer lo de las marcas y la lista.
    http.expectOne({ method: 'GET', url: '/api/admin/marcas' }).flush(MARCAS);
    http.expectOne({ method: 'GET', url: '/api/admin/cuentas-meta' }).flush(cuentas({ n1: ['m2', 'Marca Dos'] }));
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([renaser, kelin]);
    await paso();
    expect(tarjeta(0).textContent).toContain('Marca Dos');
    expect(el().textContent).toContain('Cambios guardados');
  });

  it('«Sin marca» quita la marca con marcaId nulo', async () => {
    await abrir();
    boton('Editar', tarjeta(1)).click();
    await paso();
    const form = tarjeta(1).querySelector('form')!;
    const marca = form.querySelector<HTMLSelectElement>('select[name=marca]')!;
    expect(marca.value).toBe('m1');
    marca.value = '';
    marca.dispatchEvent(new Event('change'));
    await paso();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await paso();
    const put = http.expectOne({ method: 'PUT', url: '/api/admin/cuentas-meta/whatsapp/n2/marca' });
    expect(put.request.body).toEqual({ marcaId: null });
    put.flush(null, { status: 204, statusText: 'No Content' });
    await paso();
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    http.expectOne('/api/admin/cuentas-meta').flush(cuentas({}));
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([renaser, kelin]);
    await paso();
  });

  it('sin marcas encendidas no hay selector de marca y lo demás funciona', async () => {
    await abrir([renaser], []);
    boton('Editar', tarjeta(0)).click();
    await paso();
    expect(tarjeta(0).querySelector('select[name=marca]')).toBeNull();
    expect(tarjeta(0).querySelector('select[name=proposito]')).not.toBeNull();
  });

  it('ofrece los cuatro propósitos', async () => {
    await abrir();
    boton('Editar', tarjeta(0)).click();
    await paso();
    const opciones = [...tarjeta(0).querySelectorAll<HTMLOptionElement>('select[name=proposito] option')];
    expect(opciones.map((o) => o.value)).toEqual(['VENTAS', 'EVENTOS', 'SEGUIMIENTO', 'SOPORTE']);
  });

  it('la guía sugerida se copia solo si la guía está vacía (o es la sugerida sin tocar)', async () => {
    await abrir([renaser, kelin]);
    // Número con guía propia: cambiar de propósito no la pisa.
    boton('Editar', tarjeta(1)).click();
    await paso();
    const form = tarjeta(1).querySelector('form')!;
    const select = form.querySelector<HTMLSelectElement>('select[name=proposito]')!;
    select.value = 'SOPORTE';
    select.dispatchEvent(new Event('change'));
    await paso();
    expect(form.querySelector<HTMLTextAreaElement>('textarea[name=guia]')!.value).toBe('Somos Kelin');

    // Guía vacía: se copia la sugerida; al cambiar otra vez sin tocarla, cambia a la del nuevo propósito.
    boton('Cerrar', tarjeta(1)).click();
    await paso();
    boton('Editar', tarjeta(0)).click();
    await paso();
    const form0 = tarjeta(0).querySelector('form')!;
    const sel0 = form0.querySelector<HTMLSelectElement>('select[name=proposito]')!;
    sel0.value = 'SEGUIMIENTO';
    sel0.dispatchEvent(new Event('change'));
    await paso();
    expect(form0.querySelector<HTMLTextAreaElement>('textarea[name=guia]')!.value).toBe(GUIAS_POR_PROPOSITO.SEGUIMIENTO);
    sel0.value = 'SOPORTE';
    sel0.dispatchEvent(new Event('change'));
    await paso();
    expect(form0.querySelector<HTMLTextAreaElement>('textarea[name=guia]')!.value).toBe(GUIAS_POR_PROPOSITO.SOPORTE);
  });

  it('los textos sugeridos son genéricos: ningún nombre de marca', () => {
    const textos = Object.values(GUIAS_POR_PROPOSITO);
    expect(textos).toHaveLength(4);
    for (const t of textos) {
      expect(t.trim().length).toBeGreaterThan(40);
      expect(t).not.toMatch(/renaser|kelin|para[ií]so|escuela|valeria/i);
    }
  });

  it('un 422 proposito_sin_guia del servidor se explica en llano', async () => {
    await abrir();
    boton('Editar', tarjeta(0)).click();
    await paso();
    const form = tarjeta(0).querySelector('form')!;
    const b = form.querySelector<HTMLTextAreaElement>('textarea[name=bienvenida]')!;
    b.value = 'Hola';
    b.dispatchEvent(new Event('input'));
    await paso();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await paso();
    http.expectOne({ method: 'PATCH', url: `${BASE}/n1` }).flush({ code: 'proposito_sin_guia' }, { status: 422, statusText: 'x' });
    await paso();
    expect(el().textContent).toContain('necesita su guía');
  });

  it('el asistente: nombre y tono viajan solo si cambiaron, con los límites de 40 y 60', async () => {
    await abrir();
    boton('Editar', tarjeta(0)).click();
    await paso();
    const form = tarjeta(0).querySelector('form')!;
    expect(form.querySelector('input[name=asistenteNombre]')!.getAttribute('maxlength')).toBe('40');
    expect(form.querySelector('input[name=asistenteTono]')!.getAttribute('maxlength')).toBe('60');
    const nombre = form.querySelector<HTMLInputElement>('input[name=asistenteNombre]')!;
    nombre.value = ' Valeria ';
    nombre.dispatchEvent(new Event('input'));
    await paso();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await paso();
    const req = http.expectOne({ method: 'PATCH', url: `${BASE}/n1` });
    expect(req.request.body).toEqual({ asistenteNombre: 'Valeria' });
    req.flush({ ...renaser, asistenteNombre: 'Valeria' });
    await paso();
    http.expectOne({ method: 'GET', url: BASE }).flush([{ ...renaser, asistenteNombre: 'Valeria' }, kelin]);
    await paso();
    expect(tarjeta(0).textContent).toContain('Asistente: Valeria');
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
    for (const p of ['VENTAS', 'SEGUIMIENTO', 'SOPORTE'] as const) expect(erroresDeNumero({ ...base, proposito: p })[0]).toContain('guía');
    expect(erroresDeNumero({ ...base, proposito: 'SOPORTE', guia: 'Resuelve dudas' })).toEqual([]);
    expect(erroresDeNumero({ ...base, asistenteNombre: 'x'.repeat(41) })[0]).toContain('40');
    expect(erroresDeNumero({ ...base, asistenteTono: 'x'.repeat(61) })[0]).toContain('60');
    expect(erroresDeNumero({ ...base, asistenteNombre: 'x'.repeat(40), asistenteTono: 'x'.repeat(60) })).toEqual([]);
  });
  it('cambiosDe incluye nombre y tono del asistente solo si cambiaron, y vacíos van como null', () => {
    const v = { nombre: 'Kelin Merma', numeroVisible: '51969485100', proposito: 'VENTAS' as const, bienvenida: 'Hola', guia: 'Somos Kelin' };
    expect(cambiosDe(kelin, { ...v, asistenteNombre: '', asistenteTono: '' })).toEqual({});
    expect(cambiosDe(kelin, { ...v, asistenteNombre: 'Valeria', asistenteTono: 'cercano' })).toEqual({ asistenteNombre: 'Valeria', asistenteTono: 'cercano' });
    const con = { ...kelin, asistenteNombre: 'Valeria', asistenteTono: 'cercano' };
    expect(cambiosDe(con, { ...v, asistenteNombre: '', asistenteTono: 'cercano' })).toEqual({ asistenteNombre: null });
  });
  it('cambiosDe solo manda lo distinto y vacía con null', () => {
    expect(cambiosDe(kelin, { nombre: 'Kelin Merma', numeroVisible: '+51 969 485 100', proposito: 'VENTAS', bienvenida: 'Hola', guia: 'Somos Kelin' })).toEqual({});
    expect(cambiosDe(kelin, { nombre: 'Kelin Merma', numeroVisible: '51969485100', proposito: 'VENTAS', bienvenida: '', guia: 'Somos Kelin' })).toEqual({ bienvenida: null });
  });
});
