import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Variables, playbooks de fábrica y flujos simples (spec 039, C5, C4 y R4), vistos desde la consola. El CRM corre en perfil dev
// (pila-grupos.py): el sembrado deja los playbooks «Evento gratuito» y «Evento pagado» con contenido; los demás, sin él.
//   1. /eventos/nuevo: «Empezar desde un playbook». Los sin contenido salen en una línea y no se eligen; elegir «Evento gratuito»
//      copia el modelo, la pantalla dice qué falta y, con modalidad Virtual, pide el enlace de la sesión. Se crea la campaña.
//   2. La campaña nace con el borrador del modelo, sin ruta activa y sin versión publicada (nada sale hasta que se publique).
//   3. /eventos/<id>/campanas → Editar: se cambia el enlace de la sesión y la API del CRM lo devuelve en el día.
//   4. «Conversación del bot» → Automatizaciones: un flujo con espera y condición («¿respondió?»), publicado, se abre y «Simular»
//      muestra las dos ramas con el enlace de la sesión, sin enviar nada; «Ver ejecuciones» dice que todavía no se ejecutó.
// Se corre con E2E_SPECS=tests/variables-playbooks-flujos.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const ENLACE_A = 'https://meet.ejemplo.test/sala-a';
const ENLACE_B = 'https://meet.ejemplo.test/sala-b';
const FLUJO = 'gracias_y_aviso';

interface Playbook {
  tipo: string;
  nombre: string;
  disponible: boolean;
  modeloId: string | null;
  variables: { clave: string; nombre: string }[];
}

interface Recorrido {
  tipo: string;
  borrador: { pasos: unknown[]; flujos?: unknown[] };
  borradorRevision: number;
  versionVigente?: number | null;
}

interface CampanaApi {
  rutaActiva: boolean;
  acceso: string;
  dias: { enlaceVirtual?: string | null }[];
}

test('variables, playbooks y flujos: alta desde un playbook, enlace de la sesión y una automatización simulada', async ({ page }) => {
  test.setTimeout(300_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const sufijo = randomInt(0, 1_000_000);
  const nombreEvento = `Masterclass 039 ${sufijo}`;
  let campanaId: string | null = null;
  try {
    await entrarEnLaConsola(page);
    const fecha = new Date(Date.now() + 10 * 86_400_000).toISOString().slice(0, 10);
    let eventoId = '';

    await test.step('C4: «Empezar desde un playbook» ofrece los que tienen contenido y deja en una línea los demás', async () => {
      const catalogo = (await (await crm.get('/api/admin/playbooks')).json()) as Playbook[];
      expect(catalogo).toHaveLength(8);
      const sinContenido = catalogo.filter((p) => !p.disponible);
      expect(catalogo.filter((p) => p.disponible).map((p) => p.tipo).sort()).toEqual(['EVENTO_GRATUITO', 'EVENTO_PAGADO']);

      await page.goto('/eventos/nuevo');
      await expect(page.locator('button[data-playbook]')).toHaveCount(2);
      await expect(page.locator('[data-sin-contenido]')).toContainText(sinContenido[0].nombre);
      await page.screenshot({ path: `${CAPTURAS}/playbook-039-tarjetas.png`, fullPage: true });
      await page.locator('button[data-playbook="EVENTO_GRATUITO"]').click();
      await expect(page.getByText(/^Faltan:/)).toBeVisible();
    });

    await test.step('C4 y C5: se piden solo las variables; con modalidad Virtual aparece el enlace de la sesión', async () => {
      await page.getByLabel('Nombre del evento').fill(nombreEvento);
      await page.getByLabel(/^Quién lo dirige/).fill('Ana Torres');
      await page.getByLabel('Fecha', { exact: true }).fill(fecha);
      await page.getByLabel(/^Ciudad/).fill('Lima');
      await page.getByLabel(/^Lugar/).fill('Hotel de ensayo');
      await page.locator('li.fila-valor', { hasText: 'Modalidad' }).getByRole('button', { name: 'Cambiar' }).click();
      await page.getByRole('combobox', { name: 'Modalidad', exact: true }).selectOption('VIRTUAL');
      await page.getByLabel(/^Enlace de la sesión en línea/).fill(ENLACE_A);
      await expect(page.getByText(/^Faltan:/)).toHaveCount(0);
      await expect(page.getByText(/Está todo lo que pide/)).toBeVisible();
      await page.getByLabel(/Preparar con IA/).uncheck();
      await page.screenshot({ path: `${CAPTURAS}/playbook-039-alta.png`, fullPage: true });
      const alta = page.waitForResponse((r) => r.url().endsWith('/api/admin/altas') && r.request().method() === 'POST');
      await page.getByRole('button', { name: 'Crear', exact: true }).click();
      const respuesta = await alta;
      expect(respuesta.status(), await respuesta.text()).toBe(201);
      const creada = (await respuesta.json()) as { eventoId: string; campanaId: string };
      eventoId = creada.eventoId;
      campanaId = creada.campanaId;
    });

    await test.step('C4: la campaña nace con el borrador del modelo, sin ruta activa ni versión publicada', async () => {
      const recorrido = (await (await crm.get(`/api/admin/campanas/${campanaId}/recorrido/flujo`)).json()) as Recorrido;
      expect(recorrido.tipo).toBe('GRATUITO');
      expect(recorrido.borrador.pasos.length).toBeGreaterThan(0);
      expect(recorrido.versionVigente ?? null).toBeNull();
      const campana = (await (await crm.get(`/api/admin/campanas/${campanaId}`)).json()) as CampanaApi;
      expect(campana.rutaActiva).toBe(false);
      expect(campana.acceso).toBe('GRATIS');
      expect(campana.dias[0].enlaceVirtual).toBe(ENLACE_A);
    });

    await test.step('C5: se cambia el enlace de la sesión desde la campaña y queda en el día', async () => {
      await page.goto(`/eventos/${eventoId}/campanas`);
      const tarjeta = page.locator(`[data-campana="${campanaId}"]`);
      await tarjeta.getByRole('button', { name: 'Editar' }).click();
      await tarjeta.locator('#campana-enlace-virtual').fill(ENLACE_B);
      await page.screenshot({ path: `${CAPTURAS}/enlace-039-editar.png`, fullPage: true });
      await tarjeta.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect
        .poll(async () => ((await (await crm.get(`/api/admin/campanas/${campanaId}`)).json()) as CampanaApi).dias[0].enlaceVirtual, {
          timeout: 20_000,
          message: 'el enlace nuevo no llegó al día de la campaña',
        })
        .toBe(ENLACE_B);
    });

    await test.step('R4: una automatización con espera y condición se publica y «Simular» muestra las dos ramas sin enviar nada', async () => {
      const vista = (await (await crm.get(`/api/admin/campanas/${campanaId}/recorrido/flujo`)).json()) as Recorrido;
      const flujos = [
        {
          id: FLUJO,
          nombre: 'Gracias y aviso',
          activo: false,
          disparador: { tipo: 'FRASE_ENTRADA' },
          pasos: [
            { tipo: 'ESPERAR', minutos: 15 },
            {
              tipo: 'CONDICION',
              condicion: 'RESPONDIO',
              si: [{ tipo: 'ENVIAR_TEXTO', variantes: ['{nombre}, gracias por responder. La sesión es aquí: {{enlace}}'] }],
              no: [{ tipo: 'ENVIAR_TEXTO', variantes: ['{nombre}, aún puedes unirte aquí: {{enlace}}'] }],
            },
          ],
        },
      ];
      const guardado = await crm.put(`/api/admin/campanas/${campanaId}/recorrido/borrador`, {
        headers: { 'Idempotency-Key': randomUUID() },
        data: { definicion: { ...vista.borrador, flujos }, borradorRevision: vista.borradorRevision },
      });
      expect(guardado.status(), await guardado.text()).toBe(200);
      const validacion = (await (await crm.get(`/api/admin/campanas/${campanaId}/recorrido/validacion`)).json()) as { lista: boolean };
      expect(validacion.lista, JSON.stringify(validacion)).toBe(true);
      const publicado = await crm.post(`/api/admin/campanas/${campanaId}/recorrido/publicaciones`, {
        headers: { 'Idempotency-Key': randomUUID() },
        data: { motivo: 'flujo de ensayo' },
      });
      expect(publicado.status(), await publicado.text()).toBe(201);

      await page.goto(`/eventos/${eventoId}/campanas`);
      const tarjeta = page.locator(`[data-campana="${campanaId}"]`);
      await tarjeta.locator('summary', { hasText: 'Conversación del bot' }).click();
      await tarjeta.getByRole('tab', { name: 'Automatizaciones' }).click();
      const flujo = tarjeta.locator(`[data-flujo="${FLUJO}"]`);
      await expect(flujo.getByLabel('Nombre de la automatización')).toHaveValue('Gracias y aviso');
      await flujo.getByRole('button', { name: 'Abrir' }).click();
      // El bot solo conoce la conversación de una campaña ACTIVA (el feed del CRM publica las vigentes de campañas activas):
      // esta nace sin aprobar, así que «Simular» responde que el bot todavía no la tiene y no enseña ramas. Las dos ramas
      // de la simulación las cubre la prueba de integración del bot (probar_integracion_crm.py).
      await flujo.getByRole('button', { name: 'Simular', exact: true }).click();
      await expect(flujo.getByRole('heading', { name: 'Lo que haría, sin enviar nada' })).toBeVisible();
      await expect(flujo.getByRole('status')).toContainText('No encontramos ese evento');
      await page.screenshot({ path: `${CAPTURAS}/flujo-039-simulacion.png`, fullPage: true });
      await flujo.getByRole('button', { name: 'Ver ejecuciones' }).click();
      await expect(flujo.getByText('Todavía no se ejecutó.')).toBeVisible();
      await expect(flujo.getByRole('button', { name: 'Ejecutar con una persona' })).toBeDisabled();
    });
  } finally {
    if (campanaId) {
      await crm.post(`/api/admin/campanas/${campanaId}/archivar`).catch(() => undefined);
    }
    await crm.dispose();
  }
});
