import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AdministradorasGrupo } from './administradoras-grupo';

const URL = '/api/admin/grupos-whatsapp/g1/administradores';
const GUARDADO = {
  administradora: { nombre: 'Rosa', telefonoEnmascarado: '+51 9** *** 001', activo: true },
  segundoAdministrador: null,
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('AdministradorasGrupo (spec 044, U-02)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(datos: object = GUARDADO) {
    const f = TestBed.createComponent(AdministradorasGrupo);
    f.componentRef.setInput('grupoId', 'g1');
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL }).flush(datos);
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(t))!;
    const escribir = (sel: string, v: string) => {
      const c = el.querySelector<HTMLInputElement>(sel)!;
      c.value = v;
      c.dispatchEvent(new Event('input'));
      f.detectChanges();
    };
    return { f, el, boton, escribir };
  }

  it('muestra a la administradora con el teléfono enmascarado y sin segundo administrador', async () => {
    const { el } = await pintar();
    expect(el.querySelector<HTMLInputElement>('[name="nombre-administradora"]')!.value).toBe('Rosa');
    expect(el.textContent).toContain('+51 9** *** 001');
    expect(el.querySelector('[name="nombre-segundo"]')).toBeNull();
  });

  it('sin nadie cargado pide agregar a la administradora', async () => {
    const { el, boton } = await pintar({ administradora: null, segundoAdministrador: null });
    expect(el.textContent).toContain('Este grupo no tiene administradora');
    expect(boton('Agregar administradora')).toBeTruthy();
  });

  it('valida el teléfono y, completo, guarda con el teléfono normalizado', async () => {
    const { f, el, boton, escribir } = await pintar({ administradora: null, segundoAdministrador: null });
    boton('Agregar administradora').click();
    f.detectChanges();
    escribir('[name="nombre-administradora"]', 'Rosa');
    escribir('[name="telefono-administradora"]', '911');
    expect(el.textContent).toContain('con código de país');
    expect(boton('Guardar').disabled).toBe(true);
    escribir('[name="telefono-administradora"]', '+51 911 000 001');
    boton('Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: URL });
    expect(r.request.body).toEqual({ administradora: { nombre: 'Rosa', telefono: '+51911000001', activo: true }, segundoAdministrador: null });
    r.flush(GUARDADO);
    await asentar(f);
    expect(el.textContent).toContain('Guardado');
  });

  it('agrega el segundo administrador; lo ya guardado no manda teléfono', async () => {
    const { f, boton, escribir } = await pintar();
    boton('Agregar segundo administrador').click();
    f.detectChanges();
    escribir('[name="nombre-segundo"]', 'Luis');
    escribir('[name="telefono-segundo"]', '+51911000002');
    boton('Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: URL });
    expect(r.request.body.administradora).toEqual({ nombre: 'Rosa', activo: true });
    expect(r.request.body.segundoAdministrador).toEqual({ nombre: 'Luis', telefono: '+51911000002', activo: true });
    r.flush(GUARDADO);
    await asentar(f);
  });

  it('desactivar a la administradora se guarda', async () => {
    const { f, el, boton } = await pintar();
    const caja = el.querySelector<HTMLInputElement>('[name="activo-administradora"]')!;
    caja.click();
    f.detectChanges();
    boton('Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: URL });
    expect(r.request.body.administradora.activo).toBe(false);
    r.flush(GUARDADO);
    await asentar(f);
  });

  it('un fallo se dice en llano', async () => {
    const { f, el, boton } = await pintar();
    boton('Guardar').click();
    http.expectOne({ method: 'PUT', url: URL }).flush(null, { status: 403, statusText: 'x' });
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('permiso');
  });
});
