import { createHash, createHmac, randomInt, randomUUID } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import path from 'node:path';
import { expect, request, test, type APIRequestContext, type Page } from '@playwright/test';
import { abrirFicha, buscarEnLaBandeja, CUENTA_EXTERNA, entrarEnLaConsola, SECRETO_META } from './consola';

// Cierre (spec 042, R19 a R22) visto desde la consola real. Pila de pila-grupos.py: CRM dev, bot real con canal falso,
// alertas en modo «falso» y la validación de pagos a mano (sin pasarela). Sin dinero real ni WhatsApp real.
//   1. /marcas/<id> → «Alertas al equipo»: tres responsables en orden (el último, Jefe; la primera, con silencio), minutos 1 y 2,
//      guardar, encender y ver la lista tal como quedó.
//   2. Conversaciones → Bandeja: quien pide una persona deja un pase; la tarjeta «Pase a una persona» muestra sus 3 líneas, su
//      motivo, y las alertas 1, 2 y 3 (la 3, al Jefe) con sus nombres.
//   3. /pagos «Pagos por validar»: dos capturas con su orden pendiente; «Validar pago» confirma y la fila se va; «Rechazar»
//      pide un motivo y la fila se va.
//   4. La ficha de quien pagó muestra la insignia «VIP».
// Se corre con E2E_SPECS=tests/cierre.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const SECRETO_SIMULADOR = 'renaser.pagos.secreto-simulador-e2e';
const RAIZ = path.resolve(__dirname, '..', '..', '..');

/** Lo que entra por el webhook de WhatsApp, firmado como lo firma Meta: la persona escribe o toca algo. */
async function decir(api: APIRequestContext, telefono: string, mensaje: Record<string, unknown>): Promise<void> {
  const valor = {
    metadata: { phone_number_id: CUENTA_EXTERNA },
    messages: [{ id: `wamid.cierre.${randomUUID()}`, from: telefono, timestamp: String(Math.floor(Date.now() / 1000)), ...mensaje }],
    contacts: [{ profile: { name: 'Persona de ensayo' }, wa_id: telefono }],
  };
  const crudo = JSON.stringify({ object: 'whatsapp_business_account', entry: [{ changes: [{ field: 'messages', value: valor }] }] });
  const firma = 'sha256=' + createHmac('sha256', SECRETO_META).update(crudo).digest('hex');
  const r = await api.post('/webhooks/whatsapp', { data: crudo, headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': firma } });
  expect(r.status(), await r.text()).toBe(200);
}

/** El id público de un contacto: UUID v3 de «renaser-contacto:+<teléfono>» (como `IndiceContactos.idDe`). */
function contactoId(telefonoConMas: string): string {
  const b = createHash('md5').update(`renaser-contacto:${telefonoConMas}`).digest();
  b[6] = (b[6] & 0x0f) | 0x30;
  b[8] = (b[8] & 0x3f) | 0x80;
  const x = b.toString('hex');
  return `${x.slice(0, 8)}-${x.slice(8, 12)}-${x.slice(12, 16)}-${x.slice(16, 20)}-${x.slice(20)}`;
}

function telefonoNuevo(): string {
  return `519${String(randomInt(0, 1_000_000_00)).padStart(8, '0')}`;
}

async function abrirConversacion(page: Page, telefono: string): Promise<void> {
  const filas = await buscarEnLaBandeja(page, telefono);
  await expect(filas.first()).toBeVisible({ timeout: 60_000 });
  await filas.first().click();
  await abrirFicha(page); // ahí está la tarjeta «Pase a una persona»
}

test('cierre: alertas al equipo, pase a una persona, pagos por validar y la insignia VIP', async ({ page }) => {
  test.setTimeout(600_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const bot = await request.newContext({ baseURL: variable('E2E_API_URL') });
  const sufijo = randomInt(0, 1_000_000);
  const nombreMarca = `Marca 042 ${sufijo}`;
  const cuentaId = variable('E2E_CUENTA_ID');
  const python = path.join(RAIZ, 'conversation-service', '.venv', 'bin', 'python');
  let marcaId = '';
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
    const ligada = await crm.put(`/api/admin/cuentas-meta/whatsapp/${cuentaId}/marca`, { data: { marcaId } });
    expect(ligada.status(), await ligada.text()).toBe(204);

    await test.step('R20: «Alertas al equipo»: tres responsables en orden, Jefe al final, silencio y minutos 1 y 2', async () => {
      const region = page.getByRole('region', { name: 'Alertas al equipo' });
      await expect(region.getByText('Las alertas están apagadas.')).toBeVisible();
      await expect(region.getByText('Marca a un jefe en la lista: la tercera alerta va a él.')).toBeVisible();
      await expect(region.getByRole('button', { name: 'Encender' })).toBeDisabled();

      const formulario = region.getByRole('form', { name: 'Alertas al equipo' });
      await formulario.locator('input[name="minutosSiguiente"]').fill('1');
      await formulario.locator('input[name="minutosJefe"]').fill('2');
      const equipo = [
        { nombre: 'Ana Equipo', telefono: '+51 911 000 001' },
        { nombre: 'Beto Equipo', telefono: '+51 911 000 002' },
        { nombre: 'Kelin Merma', telefono: '+51 911 000 003' },
      ];
      for (const [i, p] of equipo.entries()) {
        await formulario.getByRole('button', { name: 'Agregar responsable' }).click();
        await formulario.getByLabel('Nombre').nth(i).fill(p.nombre);
        await formulario.getByLabel('Teléfono').nth(i).fill(p.telefono);
      }
      await formulario.getByLabel('Rol').nth(2).selectOption('JEFE');
      await formulario.getByLabel('Silenciar 22:00–07:00').nth(0).check();
      await expect(region.getByText('Marca a un jefe en la lista: la tercera alerta va a él.')).toHaveCount(0);
      await formulario.getByRole('button', { name: 'Guardar' }).click();
      await expect(formulario.getByText('Guardado.')).toBeVisible({ timeout: 20_000 });

      const guardada = (await (await crm.get(`/api/admin/marcas/${marcaId}/escalamiento`)).json()) as {
        minutosSiguiente: number;
        minutosJefe: number;
        responsables: { nombre: string; rol: string; silencioDesde: string | null; telefonoEnmascarado: string }[];
      };
      expect(guardada.minutosSiguiente).toBe(1);
      expect(guardada.minutosJefe).toBe(2);
      expect(guardada.responsables.map((r) => `${r.nombre}:${r.rol}`)).toEqual(['Ana Equipo:RESPONSABLE', 'Beto Equipo:RESPONSABLE', 'Kelin Merma:JEFE']);
      expect(guardada.responsables[0].silencioDesde).not.toBeNull();
      expect(guardada.responsables[2].silencioDesde ?? null).toBeNull();

      await region.getByRole('button', { name: 'Encender' }).click();
      await region.getByRole('button', { name: 'Sí, encender' }).click();
      await expect(region.getByText('Las alertas están encendidas.')).toBeVisible({ timeout: 20_000 });
      // «Encender» solo cambia el borrador: queda vigente al guardar.
      await formulario.getByRole('button', { name: 'Guardar' }).click();
      await expect
        .poll(async () => ((await (await crm.get(`/api/admin/marcas/${marcaId}/escalamiento`)).json()) as { activo: boolean }).activo, { timeout: 20_000 })
        .toBe(true);
      await page.reload();
      const lista = page.getByRole('list', { name: 'Responsables, en orden' });
      await expect(lista.getByRole('listitem')).toHaveCount(3);
      await expect(lista.locator('[data-responsable="Kelin Merma"]').getByLabel('Rol')).toHaveValue('JEFE');
      await expect(lista.locator('[data-responsable="Ana Equipo"]').getByLabel('Silenciar 22:00–07:00')).toBeChecked();
      await expect(lista.locator('[data-responsable="Beto Equipo"]').getByLabel('Silenciar 22:00–07:00')).not.toBeChecked();
      await page.screenshot({ path: `${CAPTURAS}/cierre-alertas-marca.png`, fullPage: true });
    });

    await test.step('R19 y R20: quien pide una persona deja un pase con 3 líneas y su motivo; las alertas 1, 2 y 3 salen al equipo', async () => {
      const persona = telefonoNuevo();
      await decir(bot, persona, { type: 'text', text: { body: 'Hola, quiero información' } });
      // El menú ya salió: la persona toca «Una persona».
      await expect
        .poll(
          async () => {
            const r = await crm.get('/api/bandeja/conversaciones', { params: { search: persona.slice(-8) } });
            return r.status() === 200 ? ((await r.json()) as { items: unknown[] }).items.length : 0;
          },
          { timeout: 60_000, message: 'el bot no creó la conversación' },
        )
        .toBeGreaterThan(0);
      await decir(bot, persona, {
        type: 'interactive',
        interactive: { type: 'button_reply', button_reply: { id: 'menu:persona', title: '🙋 Una persona' } },
      });

      await abrirConversacion(page, persona.slice(-8));
      const pase = page.getByRole('region', { name: 'Pase a una persona' });
      await expect(pase).toBeVisible({ timeout: 60_000 });
      await expect(pase.getByRole('list', { name: 'Resumen' }).getByRole('listitem')).toHaveCount(3);
      await expect(pase.getByText(/Espera hace \d+ min/)).toBeVisible();
      await page.screenshot({ path: `${CAPTURAS}/cierre-pase.png`, fullPage: true });

      // Con 1 y 2 minutos y el reloj real: las tres alertas salen en unos 2 minutos (el bot revisa cada 15 s).
      const alertas = pase.getByRole('list', { name: 'Alertas al equipo' });
      await expect(async () => {
        await page.reload();
        await abrirConversacion(page, persona.slice(-8));
        const items = pase.getByRole('list', { name: 'Alertas al equipo' }).getByRole('listitem');
        await expect(items).toHaveCount(3, { timeout: 5_000 });
        await expect(items.nth(2)).toContainText('Enviada', { timeout: 5_000 }); // la 3 sale a los 2 min: ya salieron la 1 y la 2
      }).toPass({ timeout: 300_000, intervals: [15_000] });
      await expect(alertas.getByRole('listitem').nth(0)).toContainText('Alerta 1');
      await expect(alertas.getByRole('listitem').nth(0)).toContainText('a Ana Equipo');
      await expect(alertas.getByRole('listitem').nth(1)).toContainText('a Beto Equipo');
      await expect(alertas.getByRole('listitem').nth(1)).toContainText('Enviada');
      await expect(alertas.getByRole('listitem').nth(2)).toContainText('Alerta 3');
      await expect(alertas.getByRole('listitem').nth(2)).toContainText('a Kelin Merma');
      await expect(alertas.getByRole('listitem').nth(2)).toContainText('Enviada');
      await page.screenshot({ path: `${CAPTURAS}/cierre-pase-alertas.png`, fullPage: true });
    });

    // Un evento de pago de esa marca, su cuenta de cobro simulada y dos personas inscritas con su orden pendiente.
    const cuentaCobro = await crm.post('/api/admin/cobros/cuentas', {
      headers: { 'Idempotency-Key': randomUUID() },
      data: { proveedor: 'SIMULADOR', alias: 'Cuenta de ensayo', referenciaCredenciales: SECRETO_SIMULADOR },
    });
    expect([201, 409], await cuentaCobro.text()).toContain(cuentaCobro.status());
    const fecha = new Date(Date.now() + 5 * 86_400_000).toISOString().slice(0, 10);
    const nombreEvento = `Masterclass VIP 042 ${sufijo}`;
    const alta = await crm.post('/api/admin/altas', {
      headers: { 'Idempotency-Key': randomUUID() },
      data: {
        evento: { nombre: nombreEvento, quienDirige: 'Ana Torres', marcaId },
        campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Lima', sede: 'Hotel Ficticio', acceso: 'PAGO', precio: 30, moneda: 'PEN', modoCobro: 'CRM', cupos: 50 },
        prepararConIA: false,
      },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    const { eventoId, campanaId } = (await alta.json()) as { eventoId: string; campanaId: string };
    expect((await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre: nombreEvento, publicado: true } })).status()).toBe(200);
    const { slug } = (await (await crm.get(`/api/admin/eventos/${eventoId}`)).json()) as { slug: string };

    async function inscribirConCaptura(nombre: string): Promise<{ telefono: string; asistenteId: string }> {
      const telefono = telefonoNuevo();
      const intake = await crm.post('/api/intake', {
        data: {
          eventoSlug: slug, nombre, telefono: `+${telefono}`, dias: [fecha], requierePago: true,
          consentimiento: { aceptado: true, textoVersion: 'e2e-v1', canalOrigen: 'LANDING', textoAceptado: 'Acepto recibir mensajes por WhatsApp sobre este evento.' },
        },
      });
      expect(intake.status(), await intake.text()).toBe(201);
      const { asistenteId } = (await intake.json()) as { asistenteId: string };
      const orden = await crm.post('/api/admin/cobros/ordenes', { data: { asistenteId } });
      expect(((await orden.json()) as { estado: string }).estado).toBe('LISTA');
      // La persona escribe (nace su conversación), el menú de pago deja su elección y manda la captura.
      await decir(bot, telefono, { type: 'text', text: { body: 'Hola' } });
      await expect
        .poll(
          () => {
            try {
              execFileSync(python, [path.join(RAIZ, 'e2e', 'playwright', 'sembrar-eleccion.py'), telefono, asistenteId, campanaId], { env: process.env });
              return true;
            } catch {
              return false;
            }
          },
          { timeout: 60_000, message: 'el bot no creó la conversación de la persona' },
        )
        .toBe(true);
      // Se espera a que el bot conteste el texto (su turno termina) antes de mandar la captura: así no se juntan en un solo turno.
      await expect
        .poll(
          async () => {
            const lista = (await (await crm.get('/api/bandeja/conversaciones', { params: { search: telefono.slice(-8) } })).json()) as { items: { conversation_id: string }[] };
            if (!lista.items.length) return 0;
            const hilo = (await (await crm.get(`/api/bandeja/conversaciones/${lista.items[0].conversation_id}/mensajes`)).json()) as { items: { direction: string }[] };
            return hilo.items.filter((m) => m.direction === 'SALIENTE').length;
          },
          { timeout: 60_000, message: 'el bot no contestó el texto de la persona' },
        )
        .toBeGreaterThan(0);
      await decir(bot, telefono, { type: 'image', image: { id: '1001', mime_type: 'image/jpeg' } });
      return { telefono, asistenteId };
    }
    const vera = await inscribirConCaptura('Vera Validada');
    const rita = await inscribirConCaptura('Rita Rechazada');

    await test.step('R22: «Pagos por validar»: dos capturas; validar una y rechazar la otra', async () => {
      await page.goto('/pagos');
      const lista = page.getByRole('list', { name: 'Capturas por validar' });
      await expect(async () => {
        await page.reload();
        await expect(lista.getByRole('listitem')).toHaveCount(2, { timeout: 5_000 });
      }).toPass({ timeout: 120_000, intervals: [5_000] });
      const filaVera = lista.getByRole('listitem').filter({ hasText: 'Vera' });
      const filaRita = lista.getByRole('listitem').filter({ hasText: 'Rita' });
      await expect(filaVera).toContainText(nombreEvento);
      await expect(filaVera).toContainText('30');
      await page.screenshot({ path: `${CAPTURAS}/cierre-pagos-por-validar.png`, fullPage: true });

      await filaVera.getByRole('button', { name: 'Validar pago' }).click();
      await expect(filaVera.getByText(/¿Confirmas que .* llegó\?/)).toBeVisible();
      await filaVera.getByRole('button', { name: 'Sí, validar' }).click();
      await expect(page.getByText('Pago validado: la persona recibe su entrada y su grupo.')).toBeVisible({ timeout: 30_000 });
      await expect(lista.getByRole('listitem')).toHaveCount(1);

      await filaRita.getByRole('button', { name: 'Rechazar' }).click();
      await expect(filaRita.getByRole('button', { name: 'Rechazar captura' })).toBeDisabled();
      await filaRita.getByLabel('Motivo').fill('El monto no coincide');
      await filaRita.getByRole('button', { name: 'Rechazar captura' }).click();
      await expect(page.getByText('Captura rechazada: la persona recibe el aviso.')).toBeVisible({ timeout: 30_000 });
      await expect(page.getByText('No hay pagos por validar.')).toBeVisible();
      await page.screenshot({ path: `${CAPTURAS}/cierre-pagos-resueltos.png`, fullPage: true });

      const ordenVera = (await (await crm.get('/api/admin/cobros/ordenes', { params: { asistenteId: vera.asistenteId } })).json()) as { estado: string; medio: string }[];
      expect(ordenVera[0].estado).toBe('PAGADA');
      expect(ordenVera[0].medio).toBe('MANUAL');
      const ordenRita = (await (await crm.get('/api/admin/cobros/ordenes', { params: { asistenteId: rita.asistenteId } })).json()) as { estado: string }[];
      expect(ordenRita[0].estado).toBe('PENDIENTE');
    });

    await test.step('R21 y R22: la ficha de quien pagó muestra la insignia VIP; la de quien no, no', async () => {
      await page.goto(`/contactos/${contactoId('+' + vera.telefono)}`);
      await expect(page.getByRole('heading', { level: 1 })).toContainText('Vera');
      await expect(page.locator('.insignia-vip')).toHaveText('VIP');
      await page.screenshot({ path: `${CAPTURAS}/cierre-ficha-vip.png`, fullPage: true });
      await page.goto(`/contactos/${contactoId('+' + rita.telefono)}`);
      await expect(page.getByRole('heading', { level: 1 })).toContainText('Rita');
      await expect(page.locator('.insignia-vip')).toHaveCount(0);
    });
  } finally {
    if (marcaId) {
      await crm.put(`/api/admin/cuentas-meta/whatsapp/${cuentaId}/marca`, { data: { marcaId: null } }).catch(() => undefined);
    }
    await crm.dispose();
    await bot.dispose();
  }
});
