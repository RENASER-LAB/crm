import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ContenidoPlantilla, PlantillaAprobada, nombrePlantilla, nombreVariable } from './plantilla-aprobada';

const CUENTA = '0192a000-0000-7000-8000-0000000000c1';

describe('Plantilla aprobada · escribir con la ventana de 24 h cerrada', () => {
  let f: ComponentFixture<PlantillaAprobada>;
  let http: HttpTestingController;
  let elegidas: { contenido: ContenidoPlantilla; texto: string }[];

  const el = () => f.nativeElement as HTMLElement;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  async function montar(respuesta: object, status = 200, persona: string | null = null): Promise<void> {
    f = TestBed.createComponent(PlantillaAprobada);
    elegidas = [];
    f.componentRef.setInput('cuenta', CUENTA);
    f.componentRef.setInput('persona', persona);
    f.componentInstance.elegida.subscribe((c) => elegidas.push(c));
    f.detectChanges();
    expect(el().textContent).toContain('Cargando las plantillas aprobadas…');
    const req = http.expectOne((r) => r.url === '/api/bandeja/plantillas');
    expect(req.request.params.get('cuenta')).toBe(CUENTA);
    req.flush(respuesta, { status, statusText: status === 200 ? 'OK' : 'Error' });
    await paso();
  }
  const escribir = (indice: number, valor: string) => {
    const campo = el().querySelectorAll<HTMLInputElement>('input[type="text"]')[indice];
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const enviar = (i = 0) => el().querySelectorAll<HTMLButtonElement>('button.enviar')[i];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    f?.destroy();
    http.verify();
  });

  it('cada plantilla se ve con el texto que leerá la persona, y cambia mientras se llenan los datos', async () => {
    await montar({ items: [
      { name: 'retomar_conversacion', language: 'es', variables: ['1', '2'], texto: 'Hola {{1}}, seguimos con {{2}}.' },
      { name: 'cita_confirmada', language: 'es_PE', variables: [] },
    ] }, 200, 'Rosa Quispe');
    expect([...el().querySelectorAll('h3')].map((h) => h.textContent)).toEqual(['Retomar conversacion', 'Cita confirmada']);
    expect(el().querySelector('.texto')?.textContent).toBe('Hola Rosa, seguimos con ….');
    expect([...el().querySelectorAll('label span')].map((s) => s.textContent)).toEqual(['Dato 2']);
    expect(el().textContent).toContain('Cada envío tiene costo');
    expect(enviar().disabled).toBe(true);

    escribir(0, ' tu inscripción ');
    expect(el().querySelector('.texto')?.textContent).toBe('Hola Rosa, seguimos con tu inscripción.');
    enviar().click();
    expect(elegidas).toEqual([{
      contenido: { type: 'template', name: 'retomar_conversacion', language: 'es', variables: { '1': 'Rosa', '2': 'tu inscripción' } },
      texto: 'Hola Rosa, seguimos con tu inscripción.',
    }]);
  });

  it('el dato que ya se sabe no se pide, pero se puede cambiar', async () => {
    await montar({ items: [{ name: 'saludo', language: 'es', variables: ['1'], texto: 'Hola {{1}}, ¿seguimos?' }] }, 200, 'Rosa Quispe');
    expect(el().querySelector('input')).toBeNull();
    el().querySelector<HTMLButtonElement>('.cambiar')!.click();
    f.detectChanges();
    escribir(0, 'Rosita');
    enviar().click();
    expect(elegidas[0].texto).toBe('Hola Rosita, ¿seguimos?');
  });

  it('una plantilla sin datos ni texto guardado se manda tal cual', async () => {
    await montar({ items: [{ name: 'cita_confirmada', language: 'es', variables: [] }] });
    enviar().click();
    expect(elegidas).toEqual([{ contenido: { type: 'template', name: 'cita_confirmada', language: 'es' }, texto: 'Plantilla: Cita confirmada' }]);
  });

  it('un dato que no es el nombre no se adivina', async () => {
    await montar({ items: [{ name: 'aviso', language: 'es', variables: ['1'], texto: 'Tu código es {{1}}' }] }, 200, 'Rosa Quispe');
    expect(el().querySelector<HTMLInputElement>('input')!.value).toBe('');
  });

  it('sin plantillas aprobadas lo dice y sugiere qué hacer', async () => {
    await montar({ items: [] });
    expect(el().textContent).toContain('no tiene plantillas de atención aprobadas');
    expect(el().querySelector('button.enviar')).toBeNull();
  });

  it('si el bot no responde lo dice en llano y deja volver a intentar', async () => {
    await montar({ code: 'bandeja_no_disponible', message: 'x' }, 503);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('El bot no responde');
    el().querySelector<HTMLButtonElement>('button')!.click();
    http.expectOne((r) => r.url === '/api/bandeja/plantillas').flush({ items: [] });
    await paso();
    expect(el().textContent).toContain('no tiene plantillas');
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
