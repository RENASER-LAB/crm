import { experimental_AstroContainer as AstroContainer } from 'astro/container';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import { Evento, Marca, cuestionarioCorto } from '@rn/contratos';
import Registro from '../Registro.astro';
import CabeceraBase from '../CabeceraBase.astro';
import { montar } from '../montar';
import { entorno, plantilla } from './ayudas';

// Las pruebas corren desde sitio/; la raíz del repositorio está un nivel arriba.
const raiz = `${resolve(process.cwd(), '..')}/`;
const marca = Marca.parse(JSON.parse(readFileSync(`${raiz}marca/marca.json`, 'utf8')));
const sesion = (id: string, ciudad: string, fecha: string) => ({ id, ciudad, lugar: 'Teatro Fénix', fecha, hora_registro: '17:30', hora_inicio: '18:00', hora_fin: '21:00' });

function evento(modo: 'corto' | 'cuestionario', sesiones = [sesion('aqp', 'Arequipa', '2027-01-16')]) {
  return Evento.parse({
    evento: 'prueba-registro', campana: 'Alquimia para Crear Riqueza', seo: { titulo: 'Alquimia', descripcion: 'Prueba' },
    sesiones, acceso: { tipo: 'gratuito', cupos: 30 }, ponentes: ['kelin'], registro: { modo, filtro: true },
    seguimiento: { prefijo_eventos: 'Alquimia_Prueba' },
  });
}

async function render(componente: any, rn: Record<string, unknown>) {
  const c = await AstroContainer.create();
  const html = await c.renderToString(componente, { locals: { rn: { marca, base: '/', medio: () => '', ...rn } } });
  return html.replace(/<script type="module"[^>]*>\s*<\/script>/g, ''); // happy-dom no carga módulos

}

/** En las pruebas no hay PUBLIC_REGISTRO_URL: se la pone a la configuración ya renderizada. */
function conUrl(form: HTMLFormElement) {
  const s = form.querySelector('script[data-rn-config]')!;
  s.textContent = JSON.stringify({ ...JSON.parse(s.textContent!), registroUrl: 'https://registros.example/api' });
}

beforeEach(() => { document.body.innerHTML = ''; sessionStorage.clear(); });

describe('Registro.astro', () => {
  it('modo corto en la landing: un paso, sin barra, con privacidad y sin sesión si hay una sola', async () => {
    const html = await render(Registro, { evento: evento('corto'), pagina: 'landing', cuestionario: cuestionarioCorto(false) });
    document.body.innerHTML = html;
    const form = document.querySelector('form[data-rn-form]')!;
    expect(document.querySelector('[data-kit="registro"]')?.id).toBe('registro');
    expect(form.querySelectorAll('[data-rn-paso]')).toHaveLength(1);
    expect(form.querySelector('[data-rn-progreso-interno]')).toBeNull();
    expect(form.querySelector('input[name="telefono"]')?.getAttribute('type')).toBe('tel');
    expect(form.querySelector('input[name="acepta_privacidad"]')).not.toBeNull();
    expect(form.querySelector('a[href="/privacidad/"]')).not.toBeNull();
    expect(form.querySelector('[name="sesion"]')).toBeNull();
    expect(form.querySelector('[data-rn-siguiente]')?.textContent).toBe('Reservar mi lugar');
    expect(document.querySelector('[data-rn-si="pasado"]')).not.toBeNull();
  });

  it('landing con modo cuestionario: solo un botón a la página de registro', async () => {
    const html = await render(Registro, { evento: evento('cuestionario'), pagina: 'landing', cuestionario: plantilla('alquimia-filtro') });
    document.body.innerHTML = html;
    expect(document.querySelector('form')).toBeNull();
    expect(document.querySelector('a.rn-btn')?.getAttribute('href')).toBe('/registro/');
  });

  it('página de registro: todos los pasos, sesión con varias fechas y textos con los datos del evento', async () => {
    const ev = evento('cuestionario', [sesion('aqp', 'Arequipa', '2027-01-16'), sesion('cus', 'Cusco', '2027-01-22')]);
    const c = plantilla('alquimia-filtro');
    const html = await render(Registro, { evento: ev, pagina: 'registro', cuestionario: c });
    document.body.innerHTML = html;
    const pasos = document.querySelectorAll<HTMLFieldSetElement>('[data-rn-paso]');
    expect(pasos).toHaveLength(9);
    expect([...pasos].map(p => p.hidden)).toEqual([false, true, true, true, true, true, true, true, true]);
    expect(pasos[0].querySelectorAll('input[name="sesion"]')).toHaveLength(2);
    expect(document.body.textContent).toContain('presencial en Arequipa con El Alquimista');
    expect(document.body.textContent).not.toMatch(/\{\w+\}/);
    const cab = await render(CabeceraBase, { evento: ev, pagina: 'registro', cuestionario: c });
    expect(cab).toContain('<h1');
    expect(cab).toContain('Registro oficial · Arequipa');
    expect(cab).toContain('Paso 1 de 9');
  });
});

describe('montar', () => {
  it('navega por pasos, muestra errores accesibles y conserva lo escrito', async () => {
    const c = plantilla('alquimia-filtro');
    document.body.innerHTML = (await render(CabeceraBase, { evento: evento('cuestionario'), pagina: 'registro', cuestionario: c }))
      + (await render(Registro, { evento: evento('cuestionario'), pagina: 'registro', cuestionario: c }));
    const form = document.querySelector<HTMLFormElement>('form[data-rn-form]')!;
    conUrl(form);
    const t = entorno({ sesion: sessionStorage });
    montar(form, t.env);
    // la barra de la cabecera reemplaza a la del formulario
    expect(form.querySelector<HTMLElement>('[data-rn-progreso-interno]')!.hidden).toBe(true);

    const enviar = async () => { form.dispatchEvent(new Event('submit', { cancelable: true })); await new Promise(r => setTimeout(r, 0)); };
    await enviar();
    expect(form.querySelector('[data-rn-error="nombre"]')!.textContent).not.toBe('');
    expect(form.querySelector('[name="nombre"]')!.getAttribute('aria-invalid')).toBe('true');

    const escribir = (name: string, v: string) => { const el = form.querySelector<HTMLInputElement>(`[name="${name}"]`)!; el.value = v; el.dispatchEvent(new Event('input', { bubbles: true })); };
    escribir('nombre', 'Ana Pérez'); escribir('telefono', '987654321');
    expect(form.querySelector('[name="nombre"]')!.hasAttribute('aria-invalid')).toBe(false);
    await enviar();
    const pasos = form.querySelectorAll<HTMLFieldSetElement>('[data-rn-paso]');
    expect(pasos[1].hidden).toBe(false);
    expect(document.querySelector('.rn-cab [data-rn-paso-texto]')!.textContent).toBe('Paso 2 de 9');
    expect(document.activeElement?.getAttribute('name')).toBe('consciente');
    expect(t.enviados).toHaveLength(1);

    const radio = form.querySelector<HTMLInputElement>('input[name="consciente"][value="Sí, completamente"]')!;
    radio.checked = true; radio.dispatchEvent(new Event('change', { bubbles: true }));
    form.querySelector<HTMLButtonElement>('[data-rn-atras]')!.click();
    expect(pasos[0].hidden).toBe(false);
    expect(form.querySelector<HTMLInputElement>('[name="nombre"]')!.value).toBe('Ana Pérez');

    // al recargar, se retoma donde estaba
    document.body.innerHTML = (await render(Registro, { evento: evento('cuestionario'), pagina: 'registro', cuestionario: c }));
    const form2 = document.querySelector<HTMLFormElement>('form[data-rn-form]')!;
    conUrl(form2);
    montar(form2, t.env);
    expect(form2.querySelector<HTMLInputElement>('[name="nombre"]')!.value).toBe('Ana Pérez');
    expect(form2.querySelector<HTMLInputElement>('input[name="consciente"][value="Sí, completamente"]')!.checked).toBe(true);
  });
});
