import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import path from 'node:path';
import { expect, request, test, type APIRequestContext } from '@playwright/test';
import { abrirFicha, buscarEnLaBandeja, CUENTA_EXTERNA, entrarEnLaConsola, SECRETO_META } from './consola';

// Coach (spec 043, R24 a R28) visto desde la consola real, con los componentes reales de crm-ui. Pila de pila-grupos.py: CRM dev con el
// coach habilitado (informe y medición de 48 h cada minuto), bot real con el juez falso (sin gastar cuota) y canal falso.
//   1. Bandeja: la conversación cerrada muestra su puntaje con los criterios (R24); con el coach apagado dice «Sin calificar».
//   2. /experimentos: dos variantes con sus envíos, medidos y cuántos avanzaron por variante (R25).
//   3. /coach: el informe trae 3 cambios; aprobar uno crea una versión nueva del agente y revertir deja las instrucciones de antes (R26, R27).
//   4. /tablero: las cifras de la campaña (gratuita y de pago), cargar el gasto y ver el costo por venta (R28).
// Se corre con E2E_SPECS=tests/coach.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const RAIZ = path.resolve(__dirname, '..', '..', '..');
const INSTRUCCIONES = 'Eres la asesora de ventas de la marca. Responde con calidez y en pocas líneas.';
const SECRETO_SIMULADOR = 'renaser.pagos.secreto-simulador-e2e';

async function decir(api: APIRequestContext, telefono: string, texto: string): Promise<void> {
  const valor = {
    metadata: { phone_number_id: CUENTA_EXTERNA },
    messages: [{ id: `wamid.coach.${randomUUID()}`, from: telefono, timestamp: String(Math.floor(Date.now() / 1000)), type: 'text', text: { body: texto } }],
    contacts: [{ profile: { name: 'Persona de ensayo' }, wa_id: telefono }],
  };
  const crudo = JSON.stringify({ object: 'whatsapp_business_account', entry: [{ changes: [{ field: 'messages', value: valor }] }] });
  const firma = 'sha256=' + createHmac('sha256', SECRETO_META).update(crudo).digest('hex');
  const r = await api.post('/webhooks/whatsapp', { data: crudo, headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': firma } });
  expect(r.status(), await r.text()).toBe(200);
}

function sembrar(...args: string[]): void {
  execFileSync(path.join(RAIZ, 'conversation-service', '.venv', 'bin', 'python'), [path.join(RAIZ, 'e2e', 'playwright', 'sembrar-coach.py'), ...args], {
    env: process.env,
  });
}

function telefonoNuevo(): string {
  return `519${String(randomInt(0, 1_000_000_00)).padStart(8, '0')}`;
}

test('coach: puntaje en la Bandeja, pruebas A/B, informe con aprobar y revertir, y tablero con gasto', async ({ page }) => {
  test.setTimeout(900_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const bot = await request.newContext({ baseURL: variable('E2E_API_URL') });
  const cuentaId = variable('E2E_CUENTA_ID');
  const tokenCrm = variable('E2E_TOKEN_CRM');
  const sufijo = randomInt(0, 1_000_000);
  const nombreMarca = `Marca 043 ${sufijo}`;
  const fecha = new Date(Date.now() + 5 * 86_400_000).toISOString().slice(0, 10);
  const admin = (clave = randomUUID()) => ({ 'Idempotency-Key': clave });

  await expect
    .poll(async () => (await crm.get('/api/admin/numeros-whatsapp')).status(), { timeout: 90_000, message: 'el CRM no alcanza al bot' })
    .toBe(200);
  await entrarEnLaConsola(page);

  // ---- Montaje: una marca con el número del bot y dos eventos (gratuito y de pago) con su campaña y su enlace (c:…).
  const marca = await crm.post('/api/admin/marcas', { headers: admin(), data: { nombre: nombreMarca, voz: 'Cercana y clara.' } });
  expect(marca.status(), await marca.text()).toBe(201);
  const marcaId = ((await marca.json()) as { id: string }).id;
  expect((await crm.put(`/api/admin/cuentas-meta/whatsapp/${cuentaId}/marca`, { data: { marcaId } })).status()).toBe(204);
  const cuentaCobro = await crm.post('/api/admin/cobros/cuentas', {
    headers: admin(),
    data: { proveedor: 'SIMULADOR', alias: 'Cuenta de ensayo', referenciaCredenciales: SECRETO_SIMULADOR },
  });
  expect([201, 409], await cuentaCobro.text()).toContain(cuentaCobro.status());

  const playbooks = (await (await crm.get('/api/admin/playbooks')).json()) as { tipo: string; modeloId: string }[];
  const modelo = (tipo: string) => playbooks.find((p) => p.tipo === tipo)!.modeloId;
  // Las instrucciones del agente van antes de encender el coach: el primer informe ya las trae (con ellas son 3 cambios).
  const puesto = await crm.put(`/api/admin/marcas/${marcaId}/agente`, { data: { versionBase: null, instrucciones: INSTRUCCIONES, textos: {} } });
  expect(puesto.status(), await puesto.text()).toBe(200);
  const versionInicial = ((await puesto.json()) as { version: number }).version;
  const eventos: Record<'g' | 'p', { eventoId: string; campanaId: string; codigo: string; nombre: string }> = {} as never;
  for (const [k, etiqueta, pago] of [['g', 'gratuita', false], ['p', 'VIP', true]] as const) {
    const nombre = `Masterclass ${etiqueta} 043 ${sufijo}`;
    const campana = {
      dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Lima', sede: 'Hotel Ficticio', direccion: 'Av. Ejército 101', cupos: 80,
      modalidad: 'VIRTUAL', enlaceVirtual: 'https://meet.ejemplo.test/coach',
    };
    const alta = await crm.post('/api/admin/altas', {
      headers: admin(),
      data: {
        evento: { nombre, quienDirige: 'Ana Torres', marcaId },
        copiarDe: modelo(pago ? 'EVENTO_PAGADO' : 'EVENTO_GRATUITO'),
        campana: pago ? { ...campana, precio: 30, modoCobro: 'CRM' } : campana,
        prepararConIA: false,
      },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    const { eventoId, campanaId } = (await alta.json()) as { eventoId: string; campanaId: string };
    expect((await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true } })).status()).toBe(200);
    const codigo = ((await (await crm.get(`/api/admin/campanas/${campanaId}`)).json()) as { codigo: string }).codigo;
    expect((await crm.post(`/api/admin/campanas/${campanaId}/recorrido/publicaciones`, { headers: admin(), data: { motivo: 'ensayo 043' } })).status()).toBe(201);
    eventos[k] = { eventoId, campanaId, codigo, nombre };
  }

  // ---- Dos personas (una por evento) escriben con el enlace de su campaña; el bot las atiende.
  sembrar('sincronizar');
  const personas = { g: telefonoNuevo(), p: telefonoNuevo() };
  for (const k of ['g', 'p'] as const) {
    await decir(bot, personas[k], `Hola, quiero info (c:${eventos[k].codigo})`);
    await expect
      .poll(async () => {
        const r = await crm.get('/api/bandeja/conversaciones', { params: { search: personas[k].slice(-8) } });
        return r.status() === 200 ? ((await r.json()) as { items: unknown[] }).items.length : 0;
      }, { timeout: 60_000, message: 'el bot no creó la conversación' })
      .toBeGreaterThan(0);
  }

  await test.step('R24: con el coach apagado la conversación dice «Sin calificar»; al encenderlo y cerrarse, muestra su puntaje con sus criterios', async () => {
    const filas = await buscarEnLaBandeja(page, personas.g.slice(-8));
    await expect(filas.first()).toBeVisible({ timeout: 60_000 });
    await filas.first().click();
    await abrirFicha(page);
    await expect(page.getByText('Sin calificar').first()).toBeVisible({ timeout: 20_000 });
    await expect(page.locator('[data-puntaje]')).toHaveCount(0);

    // Marca → «Coach»: se encienden los dos interruptores y se guarda.
    await page.goto(`/marcas/${marcaId}`);
    const formulario = page.getByRole('form', { name: 'Coach de la marca' });
    await formulario.getByLabel('Calificar las conversaciones').check();
    await formulario.getByLabel('Informe semanal').check();
    await formulario.getByRole('button', { name: 'Guardar' }).click();
    await expect(formulario.getByRole('status')).toBeVisible({ timeout: 20_000 });
    const guardado = (await (await crm.get(`/api/admin/marcas/${marcaId}/coach`)).json()) as { califica: boolean; informe: boolean };
    expect(guardado).toEqual({ califica: true, informe: true });
    await page.screenshot({ path: `${CAPTURAS}/coach-marca-interruptores.png`, fullPage: true });

    // Las conversaciones llevan 3 h sin mensajes (no se puede esperar de verdad) y el coach de la pila las califica en su vuelta de 60 s.
    sembrar('sincronizar');
    for (const k of ['g', 'p'] as const) sembrar('envejecer-conversacion', personas[k]);
    await expect(async () => {
      const lista = await buscarEnLaBandeja(page, personas.g.slice(-8));
      await lista.first().click();
      await abrirFicha(page);
      await expect(page.locator('[data-puntaje]').first()).toBeVisible({ timeout: 5_000 });
    }).toPass({ timeout: 300_000, intervals: [10_000] });
    await expect(page.locator('[data-puntaje]').first()).toContainText(/\d+ · (Ganadora|Bien|Regular|Mejorar)/);
    await expect(page.locator('[data-criterio]').first()).toBeVisible();
    expect(await page.locator('[data-criterio]').count()).toBeGreaterThan(0);
    await page.screenshot({ path: `${CAPTURAS}/coach-bandeja-puntaje.png`, fullPage: true });
  });

  await test.step('R25: /experimentos muestra las dos variantes con sus envíos y cuántos avanzaron a las 48 h', async () => {
    const textos = ['{nombre}, ¿te reservo un lugar?', 'Hola {nombre}, ¿te cuento cómo es la sesión?'];
    const experimento = `exp-${randomUUID().slice(0, 12)}`;
    const marcados: { variante: number; telefono: string }[] = [];
    // Doce personas de verdad: entran por el enlace de la campaña gratuita y el CRM las conoce (sin eso su etapa no se puede medir).
    const hoy = new Date().toISOString().slice(0, 10);
    const rango = { marcaId, desde: hoy, hasta: new Date(Date.now() + 86_400_000).toISOString().slice(0, 10) };
    const entrantes = Array.from({ length: 12 }, () => telefonoNuevo());
    for (const t of entrantes) await decir(bot, t, `Hola, quiero info (c:${eventos.g.codigo})`);
    await expect
      .poll(async () => {
        const t = (await (await crm.get('/api/admin/tablero', { params: rango })).json()) as { campanas: { id: string; leads: number }[] };
        return t.campanas.find((c) => c.id === eventos.g.campanaId)?.leads ?? 0;
      }, { timeout: 120_000, message: 'el CRM no registró a las personas que entraron' })
      .toBe(13);
    for (let i = 0; i < 12; i++) {
      const telefono = `+${entrantes[i]}`;
      const r = await crm.post('/api/integraciones/conversacion/v1/experimentos/envios', {
        headers: { Authorization: `Bearer ${tokenCrm}`, 'Idempotency-Key': randomUUID() },
        data: {
          experimento, variante: i % 2, telefono, enviado_en: new Date().toISOString(), account_id: cuentaId,
          campana_id: eventos.g.campanaId, flujo: 'ab_gracias', paso: '1', textos,
        },
      });
      expect(r.status(), await r.text()).toBe(200);
      marcados.push({ variante: i % 2, telefono });
    }
    const lista = (await (await crm.get('/api/admin/experimentos', { params: { marcaId } })).json()) as { items: { id: string; variantes: { clave: string; envios: number }[] }[] };
    const e = lista.items.find((x) => x.variantes.reduce((n, v) => n + v.envios, 0) === 12)!;
    expect(e, 'el CRM no guardó el experimento').toBeTruthy();
    // Pasan 48 h y avanzan 1 de las 6 de la variante A y 4 de las 6 de la B.
    const avanzan = [...marcados.filter((m) => m.variante === 0).slice(0, 1), ...marcados.filter((m) => m.variante === 1).slice(0, 4)];
    sembrar('envejecer-envios', e.id);
    for (const m of avanzan) sembrar('cliente', m.telefono, eventos.g.eventoId);
    await expect
      .poll(async () => {
        const r = (await (await crm.get(`/api/admin/experimentos/${e.id}`)).json()) as { variantes: { medidos: number }[] };
        return r.variantes.map((v) => v.medidos);
      }, { timeout: 180_000, intervals: [5_000], message: 'el CRM no midió a las 48 h' })
      .toEqual([6, 6]);

    await page.goto('/experimentos');
    const tarjeta = page.locator(`[data-experimento="${e.id}"]`);
    await expect(tarjeta).toBeVisible({ timeout: 30_000 });
    const fila = (v: string) => tarjeta.locator(`[data-variante="${v}"] td`);
    await expect(fila('A').nth(1)).toHaveText('6');
    await expect(fila('A').nth(2)).toHaveText('6');
    await expect(fila('A').nth(3)).toHaveText('1');
    await expect(fila('B').nth(3)).toHaveText('4');
    await expect(tarjeta.locator('[data-veredicto]')).toContainText('Faltan');
    await page.screenshot({ path: `${CAPTURAS}/coach-experimentos.png`, fullPage: true });
  });

  await test.step('R26 y R27: el informe trae 3 cambios; aprobar crea una versión nueva del agente y revertir deja las instrucciones de antes', async () => {

    await expect(async () => {
      await page.goto('/coach');
      await expect(page.locator('app-cambio-card')).toHaveCount(3, { timeout: 5_000 });
    }).toPass({ timeout: 240_000, intervals: [10_000] });
    await page.screenshot({ path: `${CAPTURAS}/coach-informe.png`, fullPage: true });

    const tarjeta = page.locator('app-cambio-card', { hasText: 'Instrucciones del agente' });
    await expect(tarjeta).toHaveCount(1);
    await expect(tarjeta.locator('[data-antes]')).toHaveText(INSTRUCCIONES);
    const despues = (await tarjeta.locator('[data-despues]').innerText()).trim();
    expect(despues).not.toBe(INSTRUCCIONES);
    await tarjeta.getByRole('button', { name: 'Aprobar' }).click();
    await tarjeta.getByRole('button', { name: 'Sí, aprobar' }).click();
    await expect(tarjeta.locator('article')).toHaveAttribute('data-estado', 'APLICADO', { timeout: 20_000 });
    await expect(tarjeta).toContainText(`Creó la versión ${versionInicial + 1} del agente`);
    const aplicado = (await (await crm.get(`/api/admin/marcas/${marcaId}/agente`)).json()) as { version: number; instrucciones: string };
    expect(aplicado.version).toBe(versionInicial + 1);
    expect(aplicado.instrucciones.trim()).toBe(despues);
    await page.screenshot({ path: `${CAPTURAS}/coach-aprobado.png`, fullPage: true });

    await tarjeta.getByRole('button', { name: 'Revertir este cambio' }).click();
    await tarjeta.getByRole('button', { name: 'Sí, revertir' }).click();
    await expect(tarjeta.locator('article')).toHaveAttribute('data-estado', 'REVERTIDO', { timeout: 20_000 });
    const vuelta = (await (await crm.get(`/api/admin/marcas/${marcaId}/agente`)).json()) as { version: number; instrucciones: string };
    expect(vuelta.version).toBe(versionInicial + 2);
    expect(vuelta.instrucciones).toBe(INSTRUCCIONES);
    await page.screenshot({ path: `${CAPTURAS}/coach-revertido.png`, fullPage: true });
  });

  await test.step('R28: el tablero muestra las cifras de las dos campañas, se carga el gasto y sale el costo por venta', async () => {
    for (const k of ['g', 'p'] as const) sembrar('cliente', `+${personas[k]}`, eventos[k].eventoId);
    sembrar('cliente', `+${telefonoNuevo()}`, eventos.g.eventoId);
    await page.goto('/tablero');
    const selectorMarca = page.locator('select[name="marca"]');
    await expect(selectorMarca).toBeVisible({ timeout: 30_000 });
    await selectorMarca.selectOption({ value: marcaId });
    for (const k of ['g', 'p'] as const) {
      const seccion = page.locator(`[data-campana="${eventos[k].campanaId}"]`);
      await expect(seccion).toBeVisible({ timeout: 60_000 });
      await expect(seccion.locator('[data-cifra="leads"] dd').first()).toHaveText(k === 'g' ? '13' : '1');
      await expect(seccion.locator('[data-cifra="costo"] dd').first()).toContainText('sin');
    }
    const gratuita = page.locator(`[data-campana="${eventos.g.campanaId}"]`);
    await expect(gratuita.locator('[data-cifra="ventas"] dd').first()).toHaveText(/^\s*6\s*$/);   // 5 que avanzaron en R25 + la persona de R24; la otra no es lead

    const form = page.getByRole('form', { name: 'Cargar gasto' });
    await form.locator('select[name="gasto-objetivo"]').selectOption({ value: `${eventos.p.campanaId}|` });
    await form.locator('input[name="gasto-monto"]').fill('120');
    await form.getByRole('button', { name: 'Cargar gasto' }).click();
    await expect(page.getByText('Gasto guardado.')).toBeVisible({ timeout: 20_000 });
    const pago = page.locator(`[data-campana="${eventos.p.campanaId}"]`);
    // De pago: una venta (la persona en etapa Cliente) y S/ 120 de gasto → S/ 120,00 por venta.
    await expect(pago.locator('[data-cifra="ventas"] dd').first()).toHaveText(/^\s*1\s*$/);
    await expect(pago.locator('[data-cifra="costo"] dd').first()).toContainText(/120[.,]00/, { timeout: 20_000 });
    // El CRM coincide con lo que muestra la pantalla.
    const hoy = new Date().toISOString().slice(0, 10);
    const t = (await (await crm.get('/api/admin/tablero', { params: { marcaId, desde: hoy, hasta: hoy } })).json()) as { campanas: { id: string; ventas: number; costoPorVenta: number | null }[] };
    const fila = t.campanas.find((c) => c.id === eventos.p.campanaId)!;
    expect(fila.ventas).toBe(1);
    expect(Number(fila.costoPorVenta)).toBeCloseTo(120, 2);
    await page.screenshot({ path: `${CAPTURAS}/coach-tablero.png`, fullPage: true });
  });
});
