import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { Medicion, VarianteDetalle } from '../../core/campanas/campanas-api';
import { PIXELES, generadorDePrueba, medicionDePrueba, varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { MedicionLanding } from './medicion-landing';

describe('Medición en Meta y en el CRM', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(medicion: Medicion, extra: Partial<VarianteDetalle> = {}) {
    const f = TestBed.createComponent(MedicionLanding);
    f.componentRef.setInput('variante', varianteDePrueba({ medicion, versionAprobada: 1, ...extra }));
    f.detectChanges();
    if (medicion.tipo === 'SUBIDA' && (extra.versionVigente ?? 1)) http.expectOne('/api/admin/meta/pixeles').flush(PIXELES);
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  const texto = (el: HTMLElement) => (el.textContent ?? '').replace(/\s+/g, ' ');

  it('AC-01: con el Pixel en la página dice cuál es, con su nombre de Meta, y no deja cambiarlo', async () => {
    const { el } = await pintar(medicionDePrueba());
    expect(texto(el)).toContain('Esta landing usa el Pixel de Alto Rendimiento (778440021931735).');
    expect(texto(el)).toContain('Viene en la página');
    expect(texto(el)).toContain('Para usar otro Pixel, cámbialo en el diseño y sube una versión nueva.');
    expect(el.querySelector('select option[value="__escribir__"]')).toBeNull();
    // Dónde está publicada y si el Pixel activo coincide.
    expect(texto(el)).toContain('Publicada en renaser.systeme.io/mujeres-que-crean-imperios');
    expect(texto(el)).toContain('Última visita hace 3 min');
    expect(texto(el)).toContain('Coincide');
  });

  it('AC-11: si el Pixel activo en la página publicada es otro, lo avisa', async () => {
    const m = medicionDePrueba();
    const { el } = await pintar({ ...m, publicada: { ...m.publicada!, pixeles: ['1556298582507183'] } });
    expect(texto(el)).toContain('No coincide');
    expect(texto(el)).toContain('La página publicada usa el Pixel de Alquimia y Experience (1556298582507183), no el Pixel de Alto Rendimiento.');
  });

  it('AC-02: sin Pixel en la página pide elegir uno de la cuenta de Meta del CRM y propone el primero', async () => {
    const { el } = await pintar(medicionDePrueba({ pixelDelHtml: false, pixelesDelHtml: [], pixelId: null, configurada: false, publicada: null }));
    expect(texto(el)).toContain('Esta landing no tiene Pixel: elige uno para que el CRM lo agregue.');
    const opciones = [...el.querySelectorAll<HTMLOptionElement>('.tarjeta select option')].map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['Pixel de Alto Rendimiento · 778440021931735', 'Pixel de Alquimia y Experience · 1556298582507183',
      'Escribir el número de otro Pixel', 'Sin Pixel: medir solo en el CRM']);
    expect(el.querySelector<HTMLSelectElement>('.tarjeta select')!.value).toBe('778440021931735');
    expect(texto(el)).toContain('La lista sale de la cuenta de Meta del CRM.');
    expect(texto(el)).toContain('Todavía no hay visitas: revisa que el código esté pegado completo.');
  });

  it('AC-03/04: los momentos que la página no cumple no se eligen y no pasa de 7 etapas', async () => {
    const { f, el } = await pintar(medicionDePrueba());
    const pago = el.querySelector<HTMLOptionElement>('.etapas select option[value="clic:pago"]')!;
    expect(pago.disabled).toBe(true);
    expect(pago.textContent).toContain('(no está en esta página)');
    expect(texto(el)).toContain('5 de 7 · cada visita cuenta una vez por etapa');
    const agregar = [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Agregar etapa'))!;
    agregar.click();
    f.detectChanges();
    agregar.click();
    f.detectChanges();
    const lleno = [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('el máximo'))!;
    expect(lleno.disabled).toBe(true);
    expect(texto(el)).toContain('7 de 7');
    expect(texto(el)).toContain('En Meta: Etapa_Mujeres_Imperios_Nueva_Etapa');
  });

  it('AC-10: al cambiar el nombre de una etapa con datos avisa que Meta la contará como nueva, y guarda', async () => {
    const { f, el } = await pintar(medicionDePrueba());
    const nombre = el.querySelectorAll<HTMLInputElement>('.etapas input')[1];
    nombre.value = 'Llegó a la mitad';
    nombre.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(texto(el)).toContain('En Meta: Etapa_Mujeres_Imperios_Llego_A_La_Mitad · 39/50');
    expect(texto(el)).toContain('Meta la contará como una etapa nueva; lo anterior queda con el nombre viejo.');

    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Guardar la medición'))!.click();
    const pedido = http.expectOne('/api/admin/variantes/v1/medicion');
    expect(pedido.request.method).toBe('PUT');
    expect(pedido.request.body).toEqual({
      pixelId: null, prefijo: 'Mujeres_Imperios',
      etapas: [{ nombre: 'Entró', disparador: 'entro' }, { nombre: 'Llegó a la mitad', disparador: 'bajo:50' },
        { nombre: 'Empezó formulario', disparador: 'formulario' }, { nombre: 'Se registró', disparador: 'registro' },
        { nombre: 'Tocó WhatsApp', disparador: 'clic:whatsapp' }],
    });
    pedido.flush(varianteDePrueba({ medicion: medicionDePrueba() }));
    await f.whenStable();
    f.detectChanges();
    expect(texto(el)).toContain('Guardado. Se aplica en la próxima visita, sin volver a pegar nada en Systeme.io.');
  });

  it('un nombre que pasa de 50 letras en Meta no se guarda y lo dice en llano', async () => {
    const { f, el } = await pintar(medicionDePrueba());
    const nombre = el.querySelectorAll<HTMLInputElement>('.etapas input')[0];
    nombre.value = 'Llegó hasta el final de toda la página';
    nombre.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(texto(el)).toContain('El nombre en Meta pasa de 50 letras: acórtalo o usa un prefijo más corto.');
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Guardar la medición'))!.click();
    f.detectChanges();
    http.expectNone('/api/admin/variantes/v1/medicion');
    expect(texto(el)).toContain('Corrige lo marcado en rojo antes de guardar.');
  });

  describe('lo editado sin guardar no se pierde cuando la página vuelve a pedir la landing (QA F-02)', () => {
    const escribir = (input: HTMLInputElement, valor: string) => {
      input.value = valor;
      input.dispatchEvent(new Event('input'));
    };
    const prefijo = (el: HTMLElement) => el.querySelector<HTMLInputElement>('.prefijo input')!;
    const nombres = (el: HTMLElement) => [...el.querySelectorAll<HTMLInputElement>('.etapas li input')].map((i) => i.value);
    const boton = (el: HTMLElement, texto: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(texto));
    /** Lo que hace la página al volver a pedir la landing: otro objeto, aunque traiga lo mismo. */
    async function llega(f: Awaited<ReturnType<typeof pintar>>['f'], medicion: Medicion) {
      f.componentRef.setInput('variante', varianteDePrueba({ medicion, versionAprobada: 1 }));
      f.detectChanges();
      await f.whenStable();
      f.detectChanges();
    }
    async function editar(medicion = medicionDePrueba()) {
      const pintada = await pintar(medicion);
      escribir(prefijo(pintada.el), 'Sin_Guardar');
      escribir(pintada.el.querySelectorAll<HTMLInputElement>('.etapas li input')[0], 'Entró a la landing');
      pintada.el.querySelector<HTMLButtonElement>('.etapas li button[aria-label="Quitar la etapa Tocó WhatsApp"]')!.click();
      pintada.f.detectChanges();
      return pintada;
    }

    it('con la misma página y la misma medición (el sondeo de la revisión, relanzarla, descartar o aprobar) se conservan', async () => {
      const { f, el } = await editar();
      for (let i = 0; i < 3; i++) await llega(f, medicionDePrueba());
      expect(prefijo(el).value).toBe('Sin_Guardar');
      expect(nombres(el)).toEqual(['Entró a la landing', 'Bajó a la mitad', 'Empezó formulario', 'Se registró']);
      expect(texto(el)).toContain('En Meta: Etapa_Sin_Guardar_Entro_A_La_Landing');
      expect(el.querySelector('.de-fondo')).toBeNull();

      // «Guardar la medición» guarda lo editado, no lo que había antes.
      boton(el, 'Guardar la medición')!.click();
      const pedido = http.expectOne('/api/admin/variantes/v1/medicion');
      expect(pedido.request.body.prefijo).toBe('Sin_Guardar');
      expect(pedido.request.body.etapas.map((e: { nombre: string }) => e.nombre))
        .toEqual(['Entró a la landing', 'Bajó a la mitad', 'Empezó formulario', 'Se registró']);
      const guardada = medicionDePrueba({ prefijo: 'Sin_Guardar', revision: 3, etapas: medicionDePrueba().etapas.slice(0, 4)
        .map((e, i) => (i === 0 ? { ...e, nombre: 'Entró a la landing', evento: 'Etapa_Sin_Guardar_Entro_A_La_Landing', conDatos: false } : e)) });
      pedido.flush(varianteDePrueba({ medicion: guardada }));
      await f.whenStable();
      f.detectChanges();
      expect(texto(el)).toContain('Guardado. Se aplica en la próxima visita');
      expect(el.querySelector('.de-fondo')).toBeNull();

      // Ya guardado, lo que llega del CRM se vuelve a cargar en el editor.
      await llega(f, { ...guardada, prefijo: 'Otro_Prefijo', revision: 4 });
      expect(prefijo(el).value).toBe('Otro_Prefijo');
      expect(el.querySelector('.de-fondo')).toBeNull();
    });

    it('sin cambios, lo que llega del CRM se carga en el editor', async () => {
      const { f, el } = await pintar(medicionDePrueba());
      await llega(f, medicionDePrueba({ prefijo: 'Guardado_En_Otra', revision: 3 }));
      expect(prefijo(el).value).toBe('Guardado_En_Otra');
      expect(el.querySelector('.de-fondo')).toBeNull();
    });

    it('si se sube otra versión de la página mientras se edita, lo avisa, conserva lo editado y lo revisa contra la nueva', async () => {
      const { f, el } = await editar();
      const sinBajar = medicionDePrueba().disparadores.map((o) => (o.valor === 'bajo:50' ? { ...o, disponible: false, motivo: 'Esta página es muy corta para medir cuánto se baja.' } : o));
      await llega(f, medicionDePrueba({ version: 2, disparadores: sinBajar }));
      expect(prefijo(el).value).toBe('Sin_Guardar');
      expect(nombres(el)[0]).toBe('Entró a la landing');
      expect(texto(el)).toContain('La página de la landing cambió mientras editabas: hay una versión nueva. Tus cambios siguen aquí');
      expect(texto(el)).toContain('Esta página es muy corta para medir cuánto se baja.');
      // No se guarda lo que la página nueva no puede medir.
      boton(el, 'Guardar la medición')!.click();
      f.detectChanges();
      http.expectNone('/api/admin/variantes/v1/medicion');
      expect(texto(el)).toContain('Corrige lo marcado en rojo antes de guardar.');
      // Otra lectura de la misma página no repite ni quita el aviso; descartar vuelve a lo guardado.
      await llega(f, medicionDePrueba({ version: 2, disparadores: sinBajar }));
      expect(el.querySelector('.de-fondo')).not.toBeNull();
      boton(el, 'Descartar mis cambios')!.click();
      f.detectChanges();
      expect(prefijo(el).value).toBe('Mujeres_Imperios');
      expect(nombres(el)).toHaveLength(5);
      expect(el.querySelector('.de-fondo')).toBeNull();
    });

    it('si se guarda otra medición mientras se edita (otra pestaña), lo avisa sin perder lo editado', async () => {
      const { f, el } = await editar();
      await llega(f, medicionDePrueba({ prefijo: 'De_Otra_Pestana', revision: 3 }));
      expect(prefijo(el).value).toBe('Sin_Guardar');
      expect(texto(el)).toContain('Se guardó otra medición de esta landing mientras editabas');
    });

    it('AC-10: una etapa que recibe sus primeros datos mientras se edita avisa al cambiarle el nombre', async () => {
      const sinDatos = medicionDePrueba().etapas.map((e) => ({ ...e, conDatos: false }));
      const { f, el } = await pintar(medicionDePrueba({ etapas: sinDatos }));
      escribir(el.querySelectorAll<HTMLInputElement>('.etapas li input')[1], 'Llegó a la mitad');
      f.detectChanges();
      expect(texto(el)).not.toContain('Meta la contará como una etapa nueva');
      await llega(f, medicionDePrueba({ etapas: sinDatos.map((e, i) => (i === 1 ? { ...e, conDatos: true } : e)) }));
      expect(nombres(el)[1]).toBe('Llegó a la mitad');
      expect(texto(el)).toContain('Meta la contará como una etapa nueva; lo anterior queda con el nombre viejo.');
    });
  });

  it('AC-19: una landing del generador muestra su medición sin dejar editarla, con el enlace al generador', async () => {
    const { el } = await pintar(generadorDePrueba('real'));
    expect(el.querySelector('.pixel')?.textContent).toBe('Pixel de Alto Rendimiento778440021931735');
    expect(texto(el)).toContain('Prefijo Crea_Reino · 6 etapas: Entró, Vio ponentes, Vio precios, Empezó formulario, Se registró, Tocó pagar.');
    expect(texto(el)).toContain('Estas etapas se cambian en el generador de landings.');
    expect(el.querySelector('a')?.textContent).toContain('Abrir el generador');
    expect(el.querySelector('input')).toBeNull();
    expect(texto(el)).not.toContain('Dónde está publicada');
  });

  it('AC-21: en modo de prueba o publicada antes, lo dice', async () => {
    expect(texto((await pintar(generadorDePrueba('prueba'))).el))
      .toContain('Esta landing no envía datos a Meta: se publicó en modo de prueba.');
    expect(texto((await pintar(generadorDePrueba(null))).el))
      .toContain('Vuelve a publicarla desde el generador para compararla con Meta.');
  });
});
