import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext, type Page } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Grupos, clases y testimonios (spec 044, G1, G2, G5, G7, G8 y G9) vistos desde la consola real, con los componentes reales de crm-ui.
// Pila de pila-grupos.py: CRM en perfil dev, bot con canal falso y la consola con ng serve; no sale nada a WhatsApp.
//   1. Ajustes: el equipo agrega la administradora y el segundo administrador de un grupo (el teléfono se ve enmascarado al volver).
//   2. Campaña → «Calendario de grupos»: programar una publicación (con una segunda redacción, G9), duplicarla y cancelar la copia.
//   3. Campaña → «Lecciones»: una lección sin pregunta no se guarda; con pregunta sí, y el pedido de resumen es otro tipo.
//   4. «Testimonios»: el banco solo muestra lo que tiene permiso, sin teléfonos; retirar un testimonio lo saca del banco.
// Se corre con E2E_SPECS=tests/grupos-clases.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

const dia = (desdeHoy: number): string => new Date(Date.now() + desdeHoy * 86_400_000).toISOString().slice(0, 10);

async function crearGrupo(page: Page, nombre: string, enlace: string, ciudad: string): Promise<void> {
  await page.goto('/ajustes');
  const tarjeta = page.locator('app-grupos-whatsapp');
  await tarjeta.getByRole('button', { name: 'Agregar un grupo' }).click();
  await tarjeta.getByLabel('Nombre del grupo').fill(nombre);
  await tarjeta.getByLabel('Enlace de invitación').fill(enlace);
  await tarjeta.getByLabel('Ciudades que cubre').fill(ciudad);
  await tarjeta.getByRole('button', { name: 'Guardar' }).click();
  await expect(tarjeta.getByText('Guardado. El bot lo usa en un minuto.')).toBeVisible();
}

async function campana(crm: APIRequestContext, marcaId: string, nombre: string) {
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Ana Torres', marcaId },
      campana: { dias: [{ fecha: dia(6), inicio: '18:00', fin: '21:00' }], ciudad: 'Lima', sede: 'Hotel Ficticio', direccion: 'Calle Bolívar 105' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  return (await alta.json()) as { eventoId: string; campanaId: string };
}

test('grupos y clases: administradoras, calendario, lecciones y banco de testimonios', async ({ page }) => {
  test.setTimeout(600_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const tokenCrm = variable('E2E_TOKEN_CRM');
  const cuentaId = variable('E2E_CUENTA_ID');
  const sufijo = randomInt(0, 1_000_000);
  const nombreGrupo = `Grupo 044 ${sufijo}`;
  const enlaceGrupo = `https://chat.whatsapp.com/Grupos044x${sufijo}${randomInt(0, 1_000_000)}`;
  const nombreMarca = `Marca 044 ${sufijo}`;
  try {
    await expect
      .poll(async () => (await crm.get('/api/admin/numeros-whatsapp')).status(), { timeout: 90_000, message: 'el CRM no responde' })
      .toBe(200);
    await entrarEnLaConsola(page);

    const marca = await crm.post('/api/admin/marcas', { headers: { 'Idempotency-Key': randomUUID() }, data: { nombre: nombreMarca, voz: 'Cercana y clara.' } });
    expect(marca.status(), await marca.text()).toBe(201);
    const marcaId = ((await marca.json()) as { id: string }).id;
    const { eventoId, campanaId } = await campana(crm, marcaId, `Masterclass 044 ${sufijo}`);

    // ---- 1. Ajustes: las administradoras del grupo.
    await test.step('el equipo agrega la administradora y el segundo administrador de un grupo', async () => {
      await crearGrupo(page, nombreGrupo, enlaceGrupo, `Ciudad044x${sufijo}`);
      const tarjeta = page.locator('app-grupos-whatsapp li', { hasText: nombreGrupo });
      await tarjeta.getByRole('button', { name: 'Administradoras' }).click();
      const ficha = tarjeta.locator('app-administradoras-grupo');
      await expect(ficha.getByText('Este grupo no tiene administradora: sus publicaciones no saldrán.')).toBeVisible();
      await ficha.getByRole('button', { name: 'Agregar administradora' }).click();
      const principal = ficha.locator('[data-persona="administradora"]');
      await principal.getByLabel('Nombre').fill('Lucía Prado');
      await principal.getByLabel('Teléfono').fill('+51 987 654 321');
      await ficha.getByRole('button', { name: 'Agregar segundo administrador' }).click();
      const segundo = ficha.locator('[data-persona="segundo"]');
      await segundo.getByLabel('Nombre').fill('Marco Vela');
      await segundo.getByLabel('Teléfono').fill('+51 912 345 678');
      await ficha.getByRole('button', { name: 'Guardar' }).click();
      await expect(ficha.getByRole('status').filter({ hasText: /Guardad/ })).toBeVisible({ timeout: 20_000 });
      await captura(page, 'grupos-clases-01-administradoras');

      // Al volver se ve enmascarado: el teléfono completo no se devuelve a la pantalla.
      await page.goto('/ajustes');
      const otra = page.locator('app-grupos-whatsapp li', { hasText: nombreGrupo });
      await otra.getByRole('button', { name: 'Administradoras' }).click();
      const guardada = otra.locator('[data-persona="administradora"]');
      await expect(guardada.getByLabel('Nombre')).toHaveValue('Lucía Prado');
      await expect(guardada.getByText('987 654 321')).toHaveCount(0);
      await expect(guardada.getByRole('button', { name: 'Cambiar teléfono' })).toBeVisible();
    });

    // ---- 2. El calendario de la campaña.
    await test.step('la campaña programa una publicación con dos redacciones, la duplica y cancela la copia', async () => {
      await page.goto(`/eventos/${eventoId}/campanas`);
      const tarjeta = page.locator(`[data-campana="${campanaId}"]`);
      await tarjeta.locator('details.calendario-grupos > summary').click();
      const calendario = tarjeta.locator('app-calendario-grupos');
      await expect(calendario.locator('[data-estado-publicador]')).toContainText('apagado');
      await expect(calendario.getByText('Esta semana no hay publicaciones.')).toBeVisible({ timeout: 20_000 });

      const fecha = dia(1);
      await calendario.getByRole('button', { name: 'Programar una publicación' }).click();
      const formulario = calendario.getByRole('form', { name: 'Programar una publicación' });
      await expect(formulario.getByRole('button', { name: 'Guardar' })).toBeDisabled();
      await formulario.getByLabel('Grupo').selectOption({ label: nombreGrupo });
      await formulario.getByLabel('Día').fill(fecha);
      await formulario.getByLabel('Hora').fill('09:30');
      await formulario.getByLabel('Mensaje').fill('Mañana nos vemos en la masterclass. Entra aquí: {enlace}');
      await formulario.getByRole('button', { name: '+ Agregar otra redacción' }).click();
      await expect(formulario.getByLabel('Mensaje · redacción 2')).toBeVisible();
      await formulario.getByLabel('Mensaje · redacción 2').fill('Te esperamos mañana en la masterclass.');
      await expect(formulario.getByRole('button', { name: 'Guardar' })).toBeEnabled();
      await formulario.getByRole('button', { name: 'Guardar' }).click();

      // La semana que se ve es la de hoy (lunes a domingo); si mañana es lunes, cae en la siguiente.
      const publicacion = calendario.locator('[data-publicacion]');
      if (new Date(`${fecha}T12:00:00`).getDay() === 1) {
        await calendario.getByRole('button', { name: 'Semana siguiente ›' }).click();
      }
      await expect(publicacion).toHaveCount(1, { timeout: 20_000 });
      await expect(publicacion.first()).toContainText(nombreGrupo);
      await expect(publicacion.first()).toContainText('09:30');
      await captura(page, 'grupos-clases-02-calendario');

      // Duplicar el mismo día a otra hora y cancelar la copia: la original no se toca.
      await publicacion.first().getByRole('button', { name: 'Duplicar' }).click();
      await calendario.getByRole('group', { name: 'Duplicar' }).locator('input[name="duplicar-hora"]').fill('10:30');
      await calendario.getByRole('button', { name: 'Duplicar aquí' }).click();
      await expect(publicacion).toHaveCount(2, { timeout: 20_000 });
      const copia = publicacion.filter({ hasText: '10:30' });
      await copia.getByRole('button', { name: 'Cancelar' }).click();
      await copia.getByRole('button', { name: 'Sí, cancelar' }).click();
      await expect(copia).toContainText('Cancelada', { timeout: 20_000 });
      await expect(publicacion.filter({ hasText: '09:30' })).not.toContainText('Cancelada');
      const calendarioApi = (await (await crm.get(`/api/admin/campanas/${campanaId}/publicaciones-grupo`)).json()) as {
        publicaciones: { estado: string; redacciones: string[] }[];
      };
      expect(calendarioApi.publicaciones.map((x) => x.estado).sort()).toEqual(['CANCELADA', 'PROGRAMADA']);
      expect(calendarioApi.publicaciones.every((x) => x.redacciones.length === 2), 'las dos redacciones (G9) viajan al duplicar').toBe(true);
      await captura(page, 'grupos-clases-02b-duplicada-y-cancelada');
    });

    // ---- 3. Las lecciones.
    await test.step('una lección sin pregunta no se guarda; con pregunta, sí; y el pedido de resumen es otro tipo', async () => {
      await page.goto(`/eventos/${eventoId}/campanas`);
      const tarjeta = page.locator(`[data-campana="${campanaId}"]`);
      await tarjeta.locator('details.lecciones > summary').click();
      const lecciones = tarjeta.locator('app-lecciones-campana');
      await expect(lecciones.locator('[data-estado-lecciones]')).toContainText('apagadas', { timeout: 20_000 });
      await expect(lecciones.getByText('Todavía no hay lecciones.')).toBeVisible();

      await lecciones.getByRole('button', { name: 'Agregar lección' }).click();
      const formulario = lecciones.getByRole('form', { name: 'Nueva lección' });
      await formulario.getByLabel('Título').fill('Clase 1: tu precio');
      await formulario.getByLabel('Texto de la lección').fill('Hoy vemos cómo poner tu precio sin miedo.');
      await expect(formulario.getByRole('button', { name: 'Guardar' }), 'sin pregunta no se puede guardar').toBeDisabled();
      await formulario.getByLabel('Pregunta de cierre').fill('Dime tu precio');
      await expect(formulario.getByRole('button', { name: 'Guardar' }), 'la pregunta debe terminar en «?»').toBeDisabled();
      await formulario.getByLabel('Pregunta de cierre').fill('¿Qué precio cobras hoy?');
      await expect(formulario.locator('[data-vista-previa]')).toContainText('¿Qué precio cobras hoy?');
      await formulario.getByRole('button', { name: 'Guardar' }).click();
      const primera = lecciones.locator('[data-leccion]');
      await expect(primera).toHaveCount(1, { timeout: 20_000 });
      await expect(primera.first()).toContainText('1. Clase 1: tu precio');

      await lecciones.getByRole('button', { name: 'Agregar pedido de resumen' }).click();
      const pedido = lecciones.getByRole('form', { name: 'Nueva lección' });
      await expect(pedido.getByLabel('Pregunta de cierre'), 'el pedido de resumen no lleva pregunta aparte').toHaveCount(0);
      await pedido.getByLabel('Título').fill('Cuéntame cómo te fue');
      await pedido.getByLabel('Lo que se le pide').fill('¿Qué fue lo que más te movió hoy? Cuéntamelo en un audio o un mensaje.');
      await pedido.getByRole('button', { name: 'Guardar' }).click();
      await expect(lecciones.locator('[data-leccion]')).toHaveCount(2, { timeout: 20_000 });
      await expect(lecciones.locator('[data-leccion]').nth(1)).toContainText('Pedido de resumen');

      await lecciones.getByRole('button', { name: 'Encender' }).click();
      await expect(lecciones.locator('[data-estado-lecciones]')).toContainText('encendidas', { timeout: 20_000 });
      await captura(page, 'grupos-clases-03-lecciones');
    });

    // ---- 4. El banco de testimonios.
    await test.step('el banco muestra lo que tiene permiso, sin teléfonos, y retirar lo saca', async () => {
      const entrega = (cuerpo: Record<string, unknown>) =>
        crm.post('/api/integraciones/conversacion/v1/testimonios', {
          headers: { Authorization: `Bearer ${tokenCrm}`, 'Idempotency-Key': randomUUID() },
          data: { referencia: 'leccion:2', account_id: cuentaId, marca_id: marcaId, telefono: '51999111222', ...cuerpo },
        });
      const evidencia = { texto: 'sí, con mi nombre', hora: new Date().toISOString(), version_pregunta: 'v1', via: 'texto' };
      for (const [ref, nombre] of [['e2e-con-nombre', 'Ana Pérez'], ['e2e-sin-permiso', null]] as const) {
        const resumen = await entrega({ tipo: 'RESUMEN', conversacion_ref: `${ref}-${sufijo}`, campana_id: campanaId, programa: 'Masterclass', canal: 'TEXTO', pedido: 'p-1', resumen: `Me sirvió mucho (${ref})` });
        expect(resumen.status(), await resumen.text()).toBeLessThan(300);
        const permiso = await entrega(
          nombre
            ? { tipo: 'PERMISO', conversacion_ref: `${ref}-${sufijo}`, campana_id: campanaId, permiso: 'CON_NOMBRE', nombre_publico: nombre, evidencia }
            : { tipo: 'PERMISO', conversacion_ref: `${ref}-${sufijo}`, campana_id: campanaId, permiso: 'SIN_PERMISO', evidencia: { ...evidencia, texto: 'no, gracias' } },
        );
        expect(permiso.status(), await permiso.text()).toBeLessThan(300);
      }

      await page.goto('/testimonios');
      await page.getByLabel('Marca').selectOption({ label: nombreMarca });
      const tarjetas = page.locator('[data-testimonio]');
      await expect(tarjetas).toHaveCount(1, { timeout: 20_000 });
      await expect(tarjetas.first()).toContainText('Ana Pérez');
      await expect(tarjetas.first()).toContainText('Me sirvió mucho (e2e-con-nombre)');
      await expect(page.getByText('e2e-sin-permiso')).toHaveCount(0);
      const cuerpoPantalla = (await page.locator('body').innerText()).replace(/\s/g, '');
      expect(cuerpoPantalla, 'la pantalla nunca muestra teléfonos').not.toContain('51999111222');
      expect(cuerpoPantalla).not.toContain('999111222');
      await captura(page, 'grupos-clases-04-banco');

      await tarjetas.first().getByRole('button', { name: 'Retirar' }).click();
      await expect(tarjetas.first()).toContainText('Se borra el video a los 7 días');
      await tarjetas.first().getByRole('button', { name: 'Sí, retirar' }).click();
      await expect(tarjetas).toHaveCount(0, { timeout: 20_000 });
      await captura(page, 'grupos-clases-05-banco-tras-retirar');
    });
  } finally {
    await crm.dispose();
  }
});
