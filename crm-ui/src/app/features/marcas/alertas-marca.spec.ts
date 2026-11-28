import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { AlertasMarca } from './alertas-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca de prueba', slug: 'marca', iniciales: 'MP', color: '#0f766e', archivada: false, cuentas: 0 };
const URL = '/api/admin/marcas/m1/escalamiento';
const GUARDADO = {
  activo: false, minutosSiguiente: 5, minutosJefe: 15, plantillas: { alertaPaseHumano: true, alertaPaseSinAtender: false },
  responsables: [
    { id: 'r1', nombre: 'Ana', telefonoEnmascarado: '+51 9** *** 001', rol: 'RESPONSABLE', activo: true, silencioDesde: null, silencioHasta: null, cuentaId: null },
    { id: 'r2', nombre: 'Kelin', telefonoEnmascarado: '+51 9** *** 002', rol: 'JEFE', activo: true, silencioDesde: '22:00', silencioHasta: '07:00', cuentaId: null },
  ],
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('AlertasMarca (spec 042, U-03)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(datos: object | null = GUARDADO): Promise<ComponentFixture<AlertasMarca>> {
    const f = TestBed.createComponent(AlertasMarca);
    f.componentRef.setInput('marca', MARCA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL }).flush(datos);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<AlertasMarca>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<AlertasMarca>, texto: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(texto))!;
  function escribir(f: ComponentFixture<AlertasMarca>, selector: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
    c.value = valor;
    c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
    f.detectChanges();
  }
  const filas = (f: ComponentFixture<AlertasMarca>) => [...el(f).querySelectorAll<HTMLElement>('[data-responsable]')];

  it('muestra la lista en orden, el teléfono enmascarado, los minutos y que las alertas nacen apagadas', async () => {
    const f = await pintar();
    expect(filas(f).map((r) => r.getAttribute('data-responsable'))).toEqual(['Ana', 'Kelin']);
    expect(filas(f)[0].textContent).toContain('+51 9** *** 001');
    expect(el(f).querySelector<HTMLInputElement>('[name="minutosSiguiente"]')!.value).toBe('5');
    expect(el(f).querySelector<HTMLInputElement>('[name="minutosJefe"]')!.value).toBe('15');
    expect(el(f).querySelector('[data-estado-alertas]')?.textContent).toContain('apagadas');
    expect(el(f).querySelector<HTMLInputElement>('[name="silencio-1"]')!.checked).toBe(true);
  });

  it('el servidor omite los campos nulos: quien no tiene silencio no aparece silenciado', async () => {
    const sinNulos = {
      ...GUARDADO,
      responsables: GUARDADO.responsables.map((r) => (r.silencioDesde === null ? { id: r.id, nombre: r.nombre, telefonoEnmascarado: r.telefonoEnmascarado, rol: r.rol, activo: r.activo } : r)),
    };
    const f = await pintar(sinNulos);
    expect(el(f).querySelector<HTMLInputElement>('[name="silencio-0"]')!.checked).toBe(false);
    expect(el(f).querySelector<HTMLInputElement>('[name="silencio-1"]')!.checked).toBe(true);
  });

  it('avisa que falta aprobar la plantilla y que las alertas no saldrán por eso', async () => {
    const f = await pintar();
    expect(el(f).querySelector('#aviso-plantillas')?.textContent).toContain('Falta aprobar en Meta');
  });

  it('sin regla guardada arranca vacía y pide agregar a alguien', async () => {
    const f = await pintar(null);
    expect(filas(f)).toHaveLength(0);
    expect(el(f).textContent).toContain('Agrega a quien debe recibir los avisos');
  });

  it('agrega a una persona con teléfono, la sube de lugar y guarda el orden con el rol y el silencio', async () => {
    const f = await pintar();
    boton(f, 'Agregar').click();
    f.detectChanges();
    escribir(f, '[name="nombre-2"]', 'Luis');
    escribir(f, '[name="telefono-2"]', '+51 911 000 003');
    el(f).querySelector<HTMLInputElement>('[name="silencio-2"]')!.click();
    f.detectChanges();
    boton(f, 'Subir a Luis').click();
    f.detectChanges();
    expect(filas(f).map((r) => r.getAttribute('data-responsable'))).toEqual(['Ana', 'Luis', 'Kelin']);
    boton(f, 'Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: URL });
    expect(r.request.body.responsables.map((x: { nombre: string }) => x.nombre)).toEqual(['Ana', 'Luis', 'Kelin']);
    const luis = r.request.body.responsables[1];
    expect(luis).toMatchObject({ telefono: '+51911000003', rol: 'RESPONSABLE', silencioDesde: '22:00', silencioHasta: '07:00' });
    // Los ya guardados no mandan teléfono: el CRM conserva el suyo.
    expect(r.request.body.responsables[0].telefono).toBeUndefined();
    expect(r.request.body.responsables[0].id).toBe('r1');
    r.flush(GUARDADO);
    await asentar(f);
    expect(el(f).textContent).toContain('Guardado');
  });

  it('no deja guardar con minutos fuera de rango o un teléfono mal escrito, y lo dice', async () => {
    const f = await pintar();
    escribir(f, '[name="minutosSiguiente"]', '0');
    expect(el(f).textContent).toContain('Los minutos van de 1 a 60.');
    expect(boton(f, 'Guardar').disabled).toBe(true);
    escribir(f, '[name="minutosSiguiente"]', '5');
    escribir(f, '[name="minutosJefe"]', '5');
    expect(el(f).textContent).toContain('El aviso al jefe debe ir después');
    escribir(f, '[name="minutosJefe"]', '15');
    boton(f, 'Agregar').click();
    f.detectChanges();
    escribir(f, '[name="nombre-2"]', 'Luis');
    escribir(f, '[name="telefono-2"]', '911');
    expect(el(f).textContent).toContain('con código de país');
    expect(boton(f, 'Guardar').disabled).toBe(true);
  });

  it('marcar a otra persona como jefe deja a la anterior como responsable (un solo jefe)', async () => {
    const f = await pintar();
    escribir(f, '[name="rol-0"]', 'JEFE');
    expect(el(f).querySelector<HTMLSelectElement>('[name="rol-0"]')!.value).toBe('JEFE');
    expect(el(f).querySelector<HTMLSelectElement>('[name="rol-1"]')!.value).toBe('RESPONSABLE');
  });

  it('encender pide confirmar; «No» lo deja apagado y «Sí, encender» lo prende', async () => {
    const f = await pintar();
    boton(f, 'Encender').click();
    f.detectChanges();
    expect(el(f).textContent).toContain('mandarán WhatsApp');
    boton(f, 'No').click();
    f.detectChanges();
    expect(el(f).querySelector('[data-estado-alertas]')?.textContent).toContain('apagadas');
    boton(f, 'Encender').click();
    f.detectChanges();
    boton(f, 'Sí, encender').click();
    f.detectChanges();
    expect(el(f).querySelector('[data-estado-alertas]')?.textContent).toContain('encendidas');
    boton(f, 'Guardar').click();
    expect(http.expectOne({ method: 'PUT', url: URL }).request.body.activo).toBe(true);
  });

  it('no deja encender sin responsables ni jefe', async () => {
    const f = await pintar({ ...GUARDADO, responsables: [] });
    expect(boton(f, 'Encender').disabled).toBe(true);
    expect(el(f).textContent).toContain('Marca a un jefe');
  });

  it('un fallo del CRM se dice en llano y un conflicto recarga la lista vigente', async () => {
    const f = await pintar();
    escribir(f, '[name="minutosSiguiente"]', '6');
    boton(f, 'Guardar').click();
    http.expectOne({ method: 'PUT', url: URL }).flush({ code: 'x' }, { status: 409, statusText: 'Conflicto' });
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('Alguien cambió esta lista');
    http.expectOne({ method: 'GET', url: URL }).flush(GUARDADO);
    await asentar(f);
  });

  it('en una marca archivada no se edita', async () => {
    const f = TestBed.createComponent(AlertasMarca);
    f.componentRef.setInput('marca', { ...MARCA, archivada: true });
    f.detectChanges();
    TestBed.tick();
    http.expectOne(URL).flush(GUARDADO);
    await asentar(f);
    expect(boton(f, 'Guardar').disabled).toBe(true);
    expect(el(f).querySelector<HTMLInputElement>('[name="minutosSiguiente"]')!.disabled).toBe(true);
  });
});
