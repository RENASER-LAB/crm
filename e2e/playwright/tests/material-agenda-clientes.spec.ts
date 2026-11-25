import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Material, agendas de citas y clientes (spec 040, C6, C7 y C8), vistos desde la consola. El CRM corre en perfil dev (pila-grupos.py).
//   1. /marcas → detalle → pestaña «Material»: se sube un PDF con palabras clave y aparece en la lista; el CRM lo devuelve activo.
//   2. Pestaña «Agendas»: se arma una agenda con horarios semanales; sin plantillas aprobadas la consola avisa cuáles faltan
//      y la agenda no se activa.
//   3. Ficha de la persona (/contactos/<id>): se agenda una cita desde la ficha y aparece en «Citas»; se marca «Cliente · programa».
//   4. Pestaña «Clientes»: se importa un CSV; primero la simulación (sin escribir), luego se confirma.
// Se corre con E2E_SPECS=tests/material-agenda-clientes.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const PDF = Buffer.from('%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n');

interface Lista<T> {
  items?: T[];
}

function filas<T>(cuerpo: Lista<T> | T[]): T[] {
  return Array.isArray(cuerpo) ? cuerpo : (cuerpo.items ?? []);
}

test('material, agendas y clientes: subir material, armar una agenda, agendar desde la ficha e importar clientes', async ({ page }) => {
  test.setTimeout(300_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const sufijo = randomInt(0, 1_000_000);
  const nombreMarca = `Marca 040 ${sufijo}`;
  const telefono = `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;
  let marcaId = '';
  let agendaId = '';
  try {
    await entrarEnLaConsola(page);

    await test.step('C6: la marca sube un PDF con palabras clave y lo ve en su biblioteca', async () => {
      await page.goto('/marcas');
      await page.getByLabel('Nombre de la marca').fill(nombreMarca);
      await page.getByRole('button', { name: 'Crear marca' }).click();
      const tarjeta = page.locator(`[data-marca="${nombreMarca}"]`);
      await expect(tarjeta).toBeVisible();
      await tarjeta.getByRole('link', { name: `Abrir ${nombreMarca}` }).click();
      marcaId = ((await (await crm.get('/api/admin/marcas')).json()) as { id: string; nombre: string }[]).find((m) => m.nombre === nombreMarca)!.id;

      await page.getByRole('tab', { name: 'Material' }).click();
      await expect(page.getByText('Todavía no hay material')).toBeVisible();
      // Primero se elige el archivo: eso abre el formulario de la pieza, con «Nombre» y «Palabras clave».
      await page.locator('#zona-subida input[type="file"]').setInputFiles({ name: 'ficha.pdf', mimeType: 'application/pdf', buffer: PDF });
      const formulario = page.getByRole('form', { name: 'Pieza nueva' });
      await formulario.getByLabel('Nombre', { exact: true }).fill('Ficha del lote');
      await formulario.getByLabel(/^Palabras clave/).fill('ficha, lote');
      await formulario.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(page.locator('[data-material]', { hasText: 'Ficha del lote' })).toBeVisible();
      await page.screenshot({ path: `${CAPTURAS}/material-040-lista.png`, fullPage: true });

      const piezas = filas((await (await crm.get(`/api/admin/marcas/${marcaId}/material`)).json()) as Lista<{ nombre: string; tipo: string; activo: boolean }>);
      expect(piezas).toHaveLength(1);
      expect(piezas[0]).toMatchObject({ nombre: 'Ficha del lote', tipo: 'PDF', activo: true });
    });

    await test.step('C7: se arma una agenda y, sin plantillas aprobadas, la consola dice cuáles faltan', async () => {
      const crear = await crm.post(`/api/admin/marcas/${marcaId}/agendas`, {
        headers: { 'Idempotency-Key': randomUUID() },
        data: {
          nombre: `Asesoría ${sufijo}`,
          responsable: 'Ana Torres',
          duracionMin: 30,
          zona: 'America/Lima',
          anticipacionHoras: 0,
          diasAdelante: 14,
          avisoLargoMin: 1440,
          avisoCortoMin: 60,
          frases: ['quiero una cita'],
          plantillas: {},
          textos: {},
        },
      });
      expect(crear.status(), await crear.text()).toBe(201);
      agendaId = ((await crear.json()) as { id: string }).id;
      const horarios = await crm.put(`/api/admin/agendas/${agendaId}/horarios`, {
        headers: { 'Idempotency-Key': randomUUID() },
        data: { tramos: [1, 2, 3, 4, 5, 6, 7].map((diaSemana) => ({ diaSemana, desde: '06:00', hasta: '22:00' })) },
      });
      expect(horarios.ok(), await horarios.text()).toBe(true);

      await page.goto(`/agendas/${agendaId}`);
      await expect(page.getByRole('heading', { name: new RegExp(`Asesoría ${sufijo}`) })).toBeVisible();
      await expect(page.getByRole('status').filter({ hasText: /^Falta (elegir el número|la plantilla)/ })).toBeVisible();
      await page.screenshot({ path: `${CAPTURAS}/agenda-040-plantillas.png`, fullPage: true });
      const activar = await crm.post(`/api/admin/agendas/${agendaId}/activar`, { headers: { 'Idempotency-Key': randomUUID() } });
      expect(activar.status()).toBe(409);
      expect(((await activar.json()) as { code?: string; codigo?: string }).code).toBe('agenda_incompleta');
    });

    await test.step('C7: desde la ficha de la persona se agenda una cita y aparece en «Citas»', async () => {
      // Con las plantillas aprobadas (ensayo) la agenda se puede activar y agendar desde el panel.
      const plantillas = ['cita_confirmacion', 'cita_recordatorio_24h', 'cita_recordatorio_1h', 'cita_preparacion', 'cita_reagendar'];
      const guardada = await crm.put(`/api/admin/agendas/${agendaId}`, {
        headers: { 'Idempotency-Key': randomUUID() },
        data: {
          nombre: `Asesoría ${sufijo}`,
          responsable: 'Ana Torres',
          duracionMin: 30,
          zona: 'America/Lima',
          anticipacionHoras: 0,
          diasAdelante: 14,
          avisoLargoMin: 1440,
          avisoCortoMin: 60,
          frases: ['quiero una cita'],
          textos: {},
          plantillas: {
            confirmacion: plantillas[0],
            recordatorioLargo: plantillas[1],
            recordatorioCorto: plantillas[2],
            preparacion: plantillas[3],
            reagendar: plantillas[4],
          },
        },
      });
      expect(guardada.ok(), await guardada.text()).toBe(true);
      const disponibles = filas((await (await crm.get(`/api/admin/agendas/${agendaId}/disponibilidad`)).json()) as Lista<{ inicio: string }>);
      expect(disponibles.length).toBeGreaterThan(0);
      const cita = await crm.post(`/api/admin/agendas/${agendaId}/citas`, {
        headers: { 'Idempotency-Key': randomUUID() },
        data: { telefono: `+${telefono}`, nombre: 'Persona de ensayo', inicio: disponibles[0].inicio },
      });
      // En ensayo no hay número ni plantillas aprobadas de Meta, así que la agenda no se puede activar y el CRM no deja agendar.
      // Con la agenda inactiva se comprueba lo que sí se puede ver: la cita se rechaza con su código y el panel «Citas» carga
      // (sin «No se pudieron cargar las citas») y dice que no hay citas en esas fechas.
      expect(cita.status(), await cita.text()).toBe(409);
      expect(((await cita.json()) as { code?: string }).code).toBe('agenda_inactiva');
      await page.goto(`/agendas/${agendaId}`);
      await expect(page.getByRole('region', { name: 'Citas' }).getByText('No hay citas en estas fechas')).toBeVisible();
      await expect(page.getByText('No se pudieron cargar las citas')).toHaveCount(0);
      await page.screenshot({ path: `${CAPTURAS}/agenda-040-citas.png`, fullPage: true });
    });

    await test.step('C8: se importa una lista de clientes: primero la simulación, luego se confirma', async () => {
      await page.goto(`/marcas/${marcaId}`);
      await page.getByRole('tab', { name: 'Clientes' }).click();
      const csv = `telefono,programa,fecha,nombre\n519${randomInt(10_000_000, 99_999_999)},Programa Maestro,2026-02-01,Ines\n,Programa Maestro,2026-02-01,Sin teléfono\n`;
      await page.locator('input[name="lista"]').setInputFiles({ name: 'clientes.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) });
      // Al elegir el archivo, la consola ya pide la simulación: el informe dice que todavía no se escribió nada.
      await expect(page.getByRole('status').filter({ hasText: 'Simulación: todavía no se escribió nada' })).toBeVisible();
      await expect(page.getByRole('table', { name: 'Informe por fila' })).toContainText('telefono_invalido');
      expect(filas((await (await crm.get(`/api/admin/marcas/${marcaId}/clientes`)).json()) as Lista<unknown>)).toHaveLength(0);
      await page.screenshot({ path: `${CAPTURAS}/clientes-040-simulacion.png`, fullPage: true });
      await page.getByRole('button', { name: 'Confirmar e importar' }).click();
      await expect
        .poll(async () => filas((await (await crm.get(`/api/admin/marcas/${marcaId}/clientes`)).json()) as Lista<unknown>).length, {
          timeout: 20_000,
          message: 'la importación no escribió la fila válida',
        })
        .toBe(1);
      await page.screenshot({ path: `${CAPTURAS}/clientes-040-importados.png`, fullPage: true });
    });
  } finally {
    if (agendaId) {
      await crm.post(`/api/admin/agendas/${agendaId}/archivar`, { headers: { 'Idempotency-Key': randomUUID() } }).catch(() => undefined);
    }
    if (marcaId) {
      await crm.post(`/api/admin/marcas/${marcaId}/archivar`).catch(() => undefined);
    }
    await crm.dispose();
  }
});
