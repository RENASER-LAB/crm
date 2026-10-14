import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ContenidoPlantilla, PlantillaAprobada, nombrePlantilla, nombreVariable } from './plantilla-aprobada';

describe('Plantilla aprobada · escribir con la ventana de 24 h cerrada', () => {
  let f: ComponentFixture<PlantillaAprobada>;
  let http: HttpTestingController;
  let elegidas: ContenidoPlantilla[];

  const el = () => f.nativeElement as HTMLElement;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  async function montar(respuesta: object, status = 200): Promise<void> {
    f = TestBed.createComponent(PlantillaAprobada);
    elegidas = [];
    f.componentInstance.elegidaLista.subscribe((c) => elegidas.push(c));
    f.detectChanges();
    expect(el().textContent).toContain('Cargando las plantillas aprobadas…');
    http.expectOne('/api/bandeja/plantillas').flush(respuesta, { status, statusText: status === 200 ? 'OK' : 'Error' });
    await paso();
  }
  const escribir = (indice: number, valor: string) => {
    const campo = el().querySelectorAll<HTMLInputElement>('input[type="text"]')[indice];
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const enviar = () => el().querySelector<HTMLButtonElement>('button.enviar')!;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    f?.destroy();
    http.verify();
  });

  it('lista las plantillas de atención con nombres legibles y pide cada dato', async () => {
    await montar({ items: [
      { name: 'seguimiento_atencion', language: 'es', variables: ['nombre', '2'] },
      { name: 'cita_confirmada', language: 'es_PE', variables: [] },
    ] });
    const opciones = [...el().querySelectorAll('label.opcion')].map((o) => [...o.querySelectorAll('span')].map((x) => x.textContent?.trim()).join(' '));
    expect(opciones).toEqual(['Seguimiento atencion es', 'Cita confirmada es_PE']);

    el().querySelector<HTMLInputElement>('input[type="radio"]')!.click();
    f.detectChanges();
    const datos = [...el().querySelectorAll('label.dato span')].map((s) => s.textContent);
    expect(datos).toEqual(['Nombre', 'Dato 2']);
    expect(enviar().disabled).toBe(true);

    escribir(0, ' Rosa ');
    expect(enviar().disabled).toBe(true);
    escribir(1, 'sábado 18');
    expect(enviar().disabled).toBe(false);
    enviar().click();
    expect(elegidas).toEqual([
      { type: 'template', name: 'seguimiento_atencion', language: 'es', variables: { nombre: 'Rosa', '2': 'sábado 18' } },
    ]);
  });

  it('una plantilla sin datos se manda tal cual; si es la única, ya viene elegida', async () => {
    await montar({ items: [{ name: 'cita_confirmada', language: 'es', variables: [] }] });
    expect(el().querySelector<HTMLInputElement>('input[type="radio"]')!.checked).toBe(true);
    enviar().click();
    expect(elegidas).toEqual([{ type: 'template', name: 'cita_confirmada', language: 'es' }]);
  });

  it('sin plantillas aprobadas lo dice y sugiere qué hacer', async () => {
    await montar({ items: [] });
    expect(el().textContent).toContain('No hay plantillas de atención aprobadas');
    expect(el().querySelector('button.enviar')).toBeNull();
  });

  it('si el bot no responde lo dice en llano y deja volver a intentar', async () => {
    await montar({ code: 'bandeja_no_disponible', message: 'x' }, 503);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('El bot no responde');
    el().querySelector<HTMLButtonElement>('button')!.click();
    http.expectOne('/api/bandeja/plantillas').flush({ items: [] });
    await paso();
    expect(el().textContent).toContain('No hay plantillas');
  });

  it('bloqueada no deja enviar', async () => {
    await montar({ items: [{ name: 'cita_confirmada', language: 'es', variables: [] }] });
    f.componentRef.setInput('bloqueado', true);
    f.detectChanges();
    expect(enviar().disabled).toBe(true);
    expect(nombrePlantilla('aviso-de_pago')).toBe('Aviso de pago');
    expect(nombreVariable('3')).toBe('Dato 3');
  });
});
