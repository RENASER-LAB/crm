import { createHash, randomBytes, randomInt, randomUUID } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Agente con IA (spec 041, R10, R11, R14 y R18), visto desde la consola real contra el CRM. La pila es la de pila-grupos.py:
// perfil dev, canal falso y agente en modo «fake» (sin servicio de modelos), con el permiso de encender apagado por defecto.
//   1. /marcas/<id> → «Agente con IA»: instrucciones y textos fijos, versión 1; cambio, versión 2; «Volver a esta versión» la 1
//      deja una versión 3 que es copia de la 1.
//   2. Pestaña «Documentos»: crear, cambiar y desactivar un documento del cerebro.
//   3. Ajustes → «Números de WhatsApp»: «Modelo del agente» se ve sin romperse y el interruptor del agente respeta el permiso
//      (apagado: deshabilitado y con su motivo; con el permiso, enciende y apaga). Los ajustes del agente se guardan solo con permiso.
//   4. Ficha de la persona: la calificación que dejó el agente (se siembra por la API de integración del bot).
// Se corre con E2E_SPECS=tests/agente-ia.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Para probar además el encendido:
// E2E_CRM_EXTRA=--renaser.agente.encender-permitido=true. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

/** UUID v7 (el contrato de la integración exige v7 en cuenta, conversación y mensaje). */
function uuidV7(): string {
  const h = Buffer.concat([Buffer.from(Date.now().toString(16).padStart(12, '0'), 'hex'), randomBytes(10)]);
  h[6] = (h[6] & 0x0f) | 0x70;
  h[8] = (h[8] & 0x3f) | 0x80;
  const x = h.toString('hex');
  return `${x.slice(0, 8)}-${x.slice(8, 12)}-${x.slice(12, 16)}-${x.slice(16, 20)}-${x.slice(20)}`;
}

interface NumeroApi {
  id: string;
  principal: boolean;
  agenteIa?: boolean;
  agentePuedeEncender?: boolean;
  revision: number;
}

test('agente con IA: instrucciones con versiones, documentos, interruptor del número, estado del modelo y calificación', async ({ page }) => {
  test.setTimeout(240_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const sufijo = randomInt(0, 1_000_000);
  const nombreMarca = `Marca 041 ${sufijo}`;
  const v1 = `Somos una marca de ensayo ${sufijo}. Hablamos con calma y nunca prometemos resultados.`;
  const v2 = `${v1} Si piden hablar con una persona, pasamos la conversación al equipo.`;
  const textoRespaldo = 'Te ayudo con estas opciones, {nombre}:';
  let marcaId = '';
  let numeroId: string | null = null;
  try {
    await expect
      .poll(async () => (await crm.get('/api/admin/numeros-whatsapp')).status(), { timeout: 90_000, message: 'el CRM no alcanza al bot' })
      .toBe(200);
    await entrarEnLaConsola(page);

    await page.goto('/marcas');
    await page.getByLabel('Nombre de la marca').fill(nombreMarca);
    await page.getByRole('button', { name: 'Crear marca' }).click();
    const tarjeta = page.locator(`[data-marca="${nombreMarca}"]`);
    await expect(tarjeta).toBeVisible();
    await tarjeta.getByRole('link', { name: `Abrir ${nombreMarca}` }).click();
    marcaId = ((await (await crm.get('/api/admin/marcas')).json()) as { id: string; nombre: string }[]).find((m) => m.nombre === nombreMarca)!.id;

    const agente = page.getByRole('region', { name: 'Agente con IA' });
    const instrucciones = agente.locator('textarea[name="instrucciones"]');
    const versiones = agente.getByRole('list', { name: 'Versiones de las instrucciones' });

    await test.step('R10: sin instrucciones avisa; al guardar nace la versión 1 con sus textos fijos', async () => {
      await expect(agente.getByText('Sin instrucciones: el agente no atiende los números de esta marca.')).toBeVisible();
      await expect(agente.getByRole('button', { name: 'Guardar como versión nueva' })).toBeDisabled();
      await instrucciones.fill(v1);
      await agente.getByText('Textos fijos del agente').click();
      await agente.locator('input[name="texto-respaldo"]').fill(textoRespaldo);
      await expect(agente.locator('[data-previa="respaldo"]')).toContainText('Te ayudo con estas opciones, Ana:');
      await agente.getByRole('button', { name: 'Guardar como versión nueva' }).click();
      await expect(agente.getByText('Guardado como versión nueva.')).toBeVisible();
      await expect(versiones.locator('[data-version="1"]')).toContainText('Vigente');
      await expect(agente.getByText('Sin instrucciones: el agente no atiende')).toHaveCount(0);
      await page.screenshot({ path: `${CAPTURAS}/agente-041-version1.png`, fullPage: true });
      const guardada = (await (await crm.get(`/api/admin/marcas/${marcaId}/agente`)).json()) as { version: number; instrucciones: string; textos: Record<string, string> };
      expect(guardada.version).toBe(1);
      expect(guardada.instrucciones).toBe(v1);
      expect(guardada.textos['respaldo']).toBe(textoRespaldo);
    });

    await test.step('R10: cambiar las instrucciones crea la versión 2 y la 1 queda en la lista', async () => {
      await instrucciones.fill(v2);
      await agente.getByRole('button', { name: 'Guardar como versión nueva' }).click();
      await expect(versiones.locator('[data-version="2"]')).toContainText('Vigente');
      await expect(versiones.locator('[data-version="1"]')).toContainText('Volver a esta versión');
      const guardada = (await (await crm.get(`/api/admin/marcas/${marcaId}/agente`)).json()) as { version: number; instrucciones: string };
      expect(guardada.version).toBe(2);
      expect(guardada.instrucciones).toBe(v2);
    });

    await test.step('R10: «Volver a esta versión» la 1 crea la 3, copia de la 1; nada se pierde', async () => {
      await versiones.locator('[data-version="1"]').getByRole('button', { name: 'Volver a esta versión' }).click();
      await expect(agente.getByText('¿Volver a la versión 1?')).toBeVisible();
      await agente.getByRole('button', { name: 'Sí, volver' }).click();
      await expect(agente.getByText('Listo: volvimos a la versión 1 como versión nueva.')).toBeVisible();
      await expect(versiones.locator('[data-version="3"]')).toContainText('Vigente');
      await expect(versiones.locator('[data-version="3"]')).toContainText('copia de la 1');
      await expect(versiones.locator('li')).toHaveCount(3);
      await expect(instrucciones).toHaveValue(v1);
      await page.screenshot({ path: `${CAPTURAS}/agente-041-restaurada.png`, fullPage: true });
      const guardada = (await (await crm.get(`/api/admin/marcas/${marcaId}/agente`)).json()) as { version: number; instrucciones: string };
      expect(guardada.version).toBe(3);
      expect(guardada.instrucciones).toBe(v1);
    });

    await test.step('R10: documentos del cerebro: crear, cambiar y desactivar', async () => {
      await agente.getByRole('tab', { name: 'Documentos' }).click();
      const lista = agente.getByRole('list', { name: 'Documentos del agente' });
      await expect(lista).toContainText('Todavía no hay documentos.');

      await agente.getByRole('button', { name: 'Agregar un documento' }).click();
      const nuevo = agente.getByRole('form', { name: 'Documento nuevo' });
      await nuevo.getByLabel('Título').fill('Cómo es el programa');
      await nuevo.getByLabel(/^Texto/).fill('El programa dura ocho semanas y se cursa a tu ritmo.');
      await nuevo.getByLabel('Cuándo se usa').fill('programa, duración');
      await nuevo.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(agente.getByText('Guardado. El agente lo usa en un minuto.')).toBeVisible();
      const fila = lista.locator('[data-documento]', { hasText: 'Cómo es el programa' });
      await expect(fila).toContainText('Activo');
      type Docs = { titulo: string; activo: boolean; texto: string }[];
      const leerDocs = async (): Promise<Docs> => ((await (await crm.get(`/api/admin/marcas/${marcaId}/documentos`)).json()) as { items: Docs }).items;
      let docs = await leerDocs();
      expect(docs).toHaveLength(1);
      expect(docs[0].activo).toBe(true);

      await fila.getByRole('button', { name: 'Cambiar' }).click();
      const editor = agente.getByRole('form', { name: 'Cambiar documento' });
      await editor.getByLabel(/^Texto/).fill('El programa dura diez semanas y se cursa a tu ritmo.');
      await editor.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(agente.getByText('Guardado. El agente lo usa en un minuto.')).toBeVisible();
      docs = await leerDocs();
      expect(docs[0].texto).toContain('diez semanas');

      await lista.locator('[data-documento]', { hasText: 'Cómo es el programa' }).getByRole('button', { name: 'Cambiar' }).click();
      const apagar = agente.getByRole('form', { name: 'Cambiar documento' });
      await apagar.getByLabel('Activo', { exact: true }).uncheck();
      await apagar.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(lista.locator('[data-documento]', { hasText: 'Cómo es el programa' })).toContainText('Apagado');
      docs = await leerDocs();
      expect(docs[0].activo).toBe(false);
      await page.screenshot({ path: `${CAPTURAS}/agente-041-documentos.png`, fullPage: true });
    });

    await test.step('R11 y R18: estado del modelo sin romperse; el interruptor del agente respeta el permiso', async () => {
      const lista = (await (await crm.get('/api/admin/numeros-whatsapp')).json()) as NumeroApi[];
      const principal = lista.find((n) => n.principal) ?? lista[0];
      numeroId = principal.id;
      await page.goto('/ajustes');

      const estado = page.getByLabel('Modelo del agente', { exact: true }).or(page.locator('.estado', { hasText: 'Modelo del agente' })).first();
      await expect(estado).toBeVisible();
      // Con el servicio de modelos en modo falso o ausente, el estado dice qué pasa en vez de quedarse cargando o romper la página.
      await expect(estado).toContainText(/Servicio de modelos sin respuesta|Suscripción de ChatGPT|No se pudo ver el estado del modelo/);
      await expect(estado).not.toContainText('Mirando el modelo…');
      await expect(page.getByRole('list', { name: 'Números de WhatsApp' })).toBeVisible();

      const panel = page.getByRole('list', { name: 'Números de WhatsApp' }).getByRole('listitem').first();
      const bloque = panel.locator('[data-agente]');
      await expect(bloque).toBeVisible();
      await expect(bloque).toContainText('Apagado');
      const interruptor = bloque.getByRole('button', { name: /^(Encender|Apagar)$/ });
      if (principal.agentePuedeEncender === false) {
        await expect(interruptor).toBeDisabled();
        await expect(bloque).toContainText('Solo quien tiene el permiso para encender el agente puede cambiarlo.');
        await expect(interruptor).toHaveAttribute('aria-describedby', /agente-motivo-/);
        await page.screenshot({ path: `${CAPTURAS}/agente-041-interruptor-bloqueado.png`, fullPage: true });
      } else {
        await interruptor.click();
        await expect(bloque.getByRole('group', { name: 'Confirmar encender el agente' })).toContainText('el agente contesta solo');
        await bloque.getByRole('button', { name: 'Sí, encender' }).click();
        await expect.poll(async () => ((await (await crm.get('/api/admin/numeros-whatsapp')).json()) as NumeroApi[]).find((n) => n.id === numeroId)?.agenteIa).toBe(true);
        await expect(bloque.getByRole('button', { name: 'Apagar' })).toBeVisible();
        await page.screenshot({ path: `${CAPTURAS}/agente-041-encendido.png`, fullPage: true });
        await bloque.getByRole('button', { name: 'Apagar' }).click();
        await expect.poll(async () => ((await (await crm.get('/api/admin/numeros-whatsapp')).json()) as NumeroApi[]).find((n) => n.id === numeroId)?.agenteIa).toBeFalsy();
        await expect(bloque.getByRole('button', { name: 'Encender' })).toBeVisible();
      }
    });

    await test.step('R14: la ficha de la persona muestra la calificación que dejó el agente', async () => {
      const cuentaId = variable('E2E_CUENTA_ID');
      const token = variable('E2E_TOKEN_CRM');
      // La marca toma el número principal solo mientras dura este paso; el CRM resuelve la marca de la calificación por el número.
      const enlace = await crm.put(`/api/admin/cuentas-meta/whatsapp/${cuentaId}/marca`, { data: { marcaId } });
      expect(enlace.ok(), await enlace.text()).toBe(true);
      const telefono = `519${randomInt(10_000_000, 99_999_999)}`;
      // Una persona de ensayo: el registro de demostración del perfil dev la deja como asistente y el CRM la conoce.
      const registro = await crm.post('/dev/demo/registro', { data: { nombre: 'Ines de ensayo', telefono: `+${telefono}` } });
      expect(registro.status(), await registro.text()).toBe(202);
      let encontrados: { items: { id: string }[] } = { items: [] };
      await expect
        .poll(async () => {
          encontrados = (await (await crm.get(`/api/admin/contactos?q=${telefono}`)).json()) as typeof encontrados;
          return encontrados.items.length;
        }, { timeout: 60_000, message: 'el CRM no conoce a la persona que escribió' })
        .toBeGreaterThan(0);
      const contactoId = encontrados.items[0].id;

      const sujeto = {
        account_id: cuentaId,
        interlocutor: telefono,
        conversation_id: uuidV7(),
        message_id: uuidV7(),
        provider_message_id: `wamid.${randomUUID()}`,
        occurred_at: new Date().toISOString(),
        evidence_hash: createHash('sha256').update(randomUUID()).digest('hex'),
      };
      const calificada = await crm.post('/api/integraciones/conversacion/v1/personas/calificacion', {
        headers: { Authorization: `Bearer ${token}`, 'Idempotency-Key': randomUUID(), 'Content-Type': 'application/json' },
        data: { account_id: cuentaId, subject_ref: sujeto, temperatura: 'CALIENTE', negocio: 'Panadería de barrio', dolor: 'No sabe cuánto gana' },
      });
      expect(calificada.ok(), await calificada.text()).toBe(true);

      await page.goto(`/contactos/${contactoId}`);
      const calificacion = page.getByRole('list', { name: 'Calificación por marca' });
      await expect(calificacion).toBeVisible();
      const fila = calificacion.locator(`[data-calificacion="${marcaId}"]`);
      await expect(fila).toContainText(nombreMarca);
      await expect(fila).toContainText('Lo anotó el agente');
      await expect(fila).toContainText('Panadería de barrio');
      await expect(fila).toContainText('No sabe cuánto gana');
      await page.screenshot({ path: `${CAPTURAS}/agente-041-ficha-calificacion.png`, fullPage: true });
    });
  } finally {
    // Deja el número como estaba (sin marca, agente apagado) y archiva la marca: la prueba no deja huellas.
    if (numeroId) {
      const lista = (await (await crm.get('/api/admin/numeros-whatsapp')).json()) as NumeroApi[];
      const ficha = lista.find((n) => n.id === numeroId);
      if (ficha?.agenteIa) {
        await crm.patch(`/api/admin/numeros-whatsapp/${numeroId}`, { headers: { 'If-Match': String(ficha.revision) }, data: { agenteIa: false } });
      }
      await crm.put(`/api/admin/cuentas-meta/whatsapp/${numeroId}/marca`, { data: { marcaId: null } }).catch(() => undefined);
    }
    if (marcaId) {
      await crm.post(`/api/admin/marcas/${marcaId}/archivar`).catch(() => undefined);
    }
    await crm.dispose();
  }
});
