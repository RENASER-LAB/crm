import { expect, test, type Page, type Route } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { abrirFicha, abrirMasFiltros, entrarEnLaConsola } from './consola';

// Redes ▸ Automatizaciones (spec 014, F4): el flujo principal de una persona del equipo, sin servidor.
//
// La consola habla con un CRM de mentira hecho aquí mismo (page.route): así la prueba corre sin bases, sin puertos
// del proyecto y sin esperar a que el CRM tenga los endpoints de la 014. El contrato que imita es
// specs/014-redes-automatizaciones/contracts/redes-feed-y-crm.md (API de la consola).

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'test-results/capturas';
mkdirSync(CAPTURAS, { recursive: true });
const BASE = '/api/admin/redes/automatizaciones';
const AHORA = Date.now();
const iso = (minutos: number) => new Date(AHORA - minutos * 60_000).toISOString();

interface Cuenta { id: string; idExterno: string; red: string; usuario: string; estado: string; revision: number; motivoEstado?: string; limites?: object; proposito?: object }

/** Una conversación de la Bandeja tal como la manda el CRM (`ConversacionBandeja` de contracts/openapi-crm.yaml). */
type ConversacionMock = Record<string, unknown> & { canal?: string; cuenta_usuario?: string };

function crmDeMentira(page: Page) {
  // Un error de la página (no del CRM de mentira) tiene que verse en el informe, no quedar mudo.
  page.on('pageerror', (e) => console.log('ERROR EN LA PÁGINA:', e.message));
  page.on('console', async (m) => {
    if (m.type() !== 'error') return;
    const pila = await m.args()[1]?.evaluate((e: Error) => e?.stack ?? String(e)).catch(() => '');
    console.log('CONSOLA:', m.text().slice(0, 200), String(pila ?? '').split('\n').slice(0, 4).join(' | '));
  });
  const limites = { privada_h: 100, dm_h: 200, publica_h: 60 };
  // Spec 016: cada cuenta dice qué hace. @renaser.pe habla de una campaña; las otras todavía no tienen propósito.
  const proposito = { tipo: 'EVENTO', campanaId: 'camp1', campanaNombre: 'Octubre redes', campanaCodigo: 'oct-redes', valido: true };
  const cuentas: Cuenta[] = [
    { id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser.pe', estado: 'ACTIVA', revision: 1, limites, proposito },
    { id: 'c2', idExterno: '2', red: 'FACEBOOK', usuario: 'Renaser Consulting', estado: 'LIMITADA', revision: 1, limites },
    { id: 'c3', idExterno: '3', red: 'INSTAGRAM', usuario: 'escuela.renaser', estado: 'REQUIERE_RECONEXION', revision: 1, motivoEstado: 'cambió la contraseña: reconecta' },
  ];
  const reglas: Record<string, unknown>[] = [];
  const pedidos: { metodo: string; url: string; cuerpo: unknown }[] = [];
  const cuentasDeRedes = [
    { id: 'c1', red: 'INSTAGRAM', usuario: 'renaser.pe' },
    { id: 'c3', red: 'INSTAGRAM', usuario: 'escuela.renaser' },
    { id: 'c2', red: 'FACEBOOK', usuario: 'Renaser Consulting' },
  ];
  const conversaciones: ConversacionMock[] = [
    { conversation_id: '0192a000-0000-7000-8000-000000000001', interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 3, pending: true, window_until: new Date(AHORA + 20 * 3_600_000).toISOString(), last_activity: iso(6), contacto: { id: 'k1', nombre: 'Rosa Quispe' } },
    { conversation_id: '0192a000-0000-7000-8000-000000000002', interlocutor: 'ig-77', state: 'TOMADA', responsable: 'CONSOLA', revision: 5, pending: false, window_until: new Date(AHORA - 3 * 3_600_000).toISOString(), last_activity: iso(190), contacto: null, canal: 'instagram', red: 'INSTAGRAM', usuario: 'rosa_ig', cuenta_usuario: 'renaser.pe', origen: { red: 'INSTAGRAM', usuario: 'renaser.pe', publicacionExterna: 'm1', reglaId: 'r1' } },
  ];

  const json = (r: Route, cuerpo: unknown, status = 200) =>
    r.fulfill({ status, contentType: 'application/json', body: JSON.stringify(cuerpo) });

  return {
    pedidos, reglas, cuentas,
    async instalar() {
      await page.route('**/api/**', async (r) => {
        const u = new URL(r.request().url());
        const ruta = u.pathname;
        const metodo = r.request().method();
        const cuerpo = r.request().postDataJSON?.() ?? null;
        pedidos.push({ metodo, url: ruta + u.search, cuerpo });

        if (ruta === '/api/asistentes') return json(r, { content: [], totalElements: 0 });
        if (ruta === '/api/admin/redes/estado') return json(r, { modo: 'fake', clave: 'VALIDA' });
        if (ruta === '/api/admin/redes/tiktok/estado') return json(r, { modo: 'apagado' });
        if (ruta === '/api/admin/redes/cuentas') return json(r, { cuentas: [], copia: false });
        if (ruta === '/api/admin/redes/paginas') return json(r, { paginas: [], copia: false });

        if (ruta === `${BASE}/cuentas` && metodo === 'GET') return json(r, cuentas);
        let m = ruta.match(new RegExp(`^${BASE}/cuentas/([^/]+)/(pausar|reanudar)$`));
        if (m && metodo === 'POST') {
          const c = cuentas.find((x) => x.id === m![1])!;
          c.estado = m[2] === 'pausar' ? 'PAUSADA' : 'ACTIVA';
          return json(r, c);
        }
        m = ruta.match(new RegExp(`^${BASE}/cuentas/([^/]+)/salud$`));
        if (m) {
          const c = cuentas.find((x) => x.id === m![1])!;
          if (c.estado === 'REQUIERE_RECONEXION') {
            return json(r, { cuentaId: c.id, estado: c.estado, tokenValido: false, webhookSuscrito: true, ultimoEventoEn: iso(300), cola: 0, ultimoError: 'Instagram dice que cambiaron la contraseña.', ultimoErrorEn: iso(240), latidoPorteroEn: iso(1), fuente: 'PORTERO' });
          }
          return json(r, {
            cuentaId: c.id, estado: c.estado, tokenValido: true, tokenVenceEn: '2026-12-01T00:00:00Z', webhookSuscrito: true, ultimoEventoEn: iso(3),
            cola: c.estado === 'LIMITADA' ? 41 : 2, cupo: { privada_h: 100, dm_h: 200, publica_h: 60 },
            cupoUsado: { privada_h: c.estado === 'LIMITADA' ? 100 : 12, dm_h: 7, publica_h: 3 }, latidoPorteroEn: iso(1), fuente: 'PORTERO',
          });
        }
        if (ruta === `${BASE}/publicaciones`) return json(r, [{ id: 'm1', titulo: 'Reel del 12/10: cómo cobrar tu primer cliente' }, { id: 'm2', titulo: 'Foto del taller de Lima' }]);
        if (ruta === `${BASE}/reglas` && metodo === 'GET') return json(r, reglas);
        if (ruta === `${BASE}/reglas` && metodo === 'POST') {
          const nueva = { id: `r${reglas.length + 1}`, activa: true, version: 1, revision: 1, ...(cuerpo as object) };
          reglas.unshift(nueva);
          return json(r, nueva, 201);
        }
        if (ruta === `${BASE}/reglas/simular`) {
          const texto: string = (cuerpo as { evento: { texto: string } }).evento.texto.toLowerCase();
          if (texto.includes('no quiero')) return json(r, { decisiones: [{ paso: 'PALABRAS', resultado: 'COINCIDE' }, { paso: 'EXCLUSION', resultado: 'EXCLUIDO', motivo: 'EXCLUIDO' }] });
          if (texto.includes('catalog')) return json(r, { decisiones: [{ paso: 'PALABRAS', resultado: 'COINCIDE', motivo: 'COINCIDIO' }, { paso: 'RESPONDER_PUBLICO', resultado: 'RESPONDERIA' }, { paso: 'ENVIAR_DM', resultado: 'RESPONDERIA' }] });
          return json(r, { decisiones: [{ paso: 'PALABRAS', resultado: 'NO_COINCIDE', motivo: 'SIN_COINCIDENCIA' }] });
        }
        m = ruta.match(new RegExp(`^${BASE}/reglas/([^/]+)/(activar|desactivar)$`));
        if (m) return json(r, { ...reglas.find((x) => x.id === m![1]), activa: m[2] === 'activar' });
        if (ruta === `${BASE}/interacciones`) {
          return json(r, [
            { id: 'i1', cuentaId: 'c1', ocurrioEn: iso(4), tipo: 'COMENTARIO', texto: 'Catálogo!!! 😍', resultado: 'COINCIDIO', motivo: 'El comentario tenía la palabra de la regla.' },
            { id: 'i2', cuentaId: 'c1', ocurrioEn: iso(11), tipo: 'COMENTARIO', texto: 'no quiero catálogo, gracias', resultado: 'IGNORADO', motivo: 'EXCLUIDO' },
            { id: 'i3', cuentaId: 'c1', ocurrioEn: iso(35), tipo: 'COMENTARIO', texto: 'precio?', resultado: 'COINCIDIO', motivo: 'No sabemos si el mensaje salió: la red no lo confirmó.' },
          ]);
        }
        if (ruta === `${BASE}/embudo`) {
          return json(r, { publicaciones: [
            { publicacionExterna: 'm1', titulo: 'Reel del 12/10', etapas: [{ etapa: 'COMENTARIO', personas: 400 }, { etapa: 'DM', personas: 380 }, { etapa: 'WHATSAPP', personas: 150 }, { etapa: 'INSCRIPCION', personas: 33 }, { etapa: 'ASISTENCIA', personas: 18 }] },
            { publicacionExterna: 'm2', titulo: 'Foto del taller de Lima', etapas: [{ etapa: 'COMENTARIO', personas: 82 }, { etapa: 'DM', personas: 75 }, { etapa: 'WHATSAPP', personas: 21 }, { etapa: 'INSCRIPCION', personas: 5 }, { etapa: 'ASISTENCIA', personas: 3 }] },
          ] });
        }
        if (ruta === `${BASE}/puente`) return json(r, { enlace: 'https://wa.me/51999888777?text=Hola%20(c%3Aoct-redes)', qrPng: PNG_1X1 });

        if (ruta.startsWith('/api/admin/eventos') && ruta.endsWith('/campanas')) return json(r, [{ id: 'camp1', eventoId: 'e1', nombre: 'Octubre redes', codigo: 'oct-redes', estado: 'ACTIVA', variantes: [], diaEventoId: null, inscripcionWhatsappDelEvento: true, saludoWa: null }]);
        if (ruta === '/api/admin/eventos' || ruta === '/api/eventos') return json(r, [{ id: 'e1', nombre: 'Taller de octubre' }]);

        // Bandeja (spec 011) con una conversación que viene de Instagram. Desde #30 el CRM manda el @ de la persona
        // (`usuario`) y el de NUESTRA cuenta (`cuenta_usuario`), y filtra por red y por cuenta en el servidor.
        if (ruta === '/api/bandeja/cuentas-de-redes') return json(r, { items: cuentasDeRedes });
        if (ruta === '/api/bandeja/conversaciones') {
          const red = u.searchParams.get('red');
          const cuenta = cuentasDeRedes.find((k) => k.id === u.searchParams.get('cuenta'));
          const items = conversaciones.filter(
            (c) => (!red || (c.canal ?? 'whatsapp').toUpperCase() === red) && (!cuenta || c.cuenta_usuario === cuenta.usuario),
          );
          return json(r, { items, next_cursor: null, total: items.length, total_en_todas: items.length });
        }
        if (/^\/api\/bandeja\/conversaciones\/[^/]+\/mensajes$/.test(ruta)) return json(r, { items: [{ message_id: 'm-1', sequence: 1, direction: 'ENTRANTE', content: { type: 'text', text: { body: 'CATÁLOGO' } }, occurred_at: iso(200), source: 'INSTAGRAM' }], next_cursor: null });
        if (ruta === '/api/bandeja/estado') return json(r, { available: true });
        if (ruta === '/api/bandeja/pendientes') return json(r, { total: 1, hayMas: false, items: [] });

        if (ruta === '/api/admin/panel/canales') return json(r, { canales: [] });
        // Lo que esta prueba no mira (paneles, seguimientos…): vacío.
        return metodo === 'GET' ? json(r, []) : json(r, {});
      });
    },
  };
}

// PNG de 1x1 píxel (el QR de verdad lo dibuja el CRM).
const PNG_1X1 = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==';

test.use({ viewport: { width: 1366, height: 820 }, serviceWorkers: 'block' });

test('crear una automatización: cuenta, reel, palabra clave, respuesta pública y mensaje con botón; ver la salud', async ({ page }) => {
  const crm = crmDeMentira(page);
  await crm.instalar();
  await entrarEnLaConsola(page);

  await page.goto('/redes');
  await page.getByRole('tab', { name: 'Automatizaciones' }).click();
  await expect(page.getByRole('heading', { name: 'Automatizaciones', level: 1 })).toBeVisible();

  // --- Cuentas: estado en palabras, interruptor y reconexión
  await expect(page.getByText('@renaser.pe')).toBeVisible();
  await expect(page.getByText('Funciona').first()).toBeVisible();
  await expect(page.getByText('Descansando').first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Volver a conectar' })).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/01-cuentas.png` });

  const interruptor = page.getByRole('switch', { name: 'Cuenta @escuela.renaser' });
  await expect(interruptor).toHaveCount(0);
  // Spec 016: cada cuenta dice qué hace. @renaser.pe ya habla de su campaña, así que se apaga y se enciende sin
  // el aviso de «todavía no sabe qué contestar» (ese aviso lo recorre redes-recorrido-local.spec.ts).
  const filaIg = page.locator('li.fila', { hasText: '@renaser.pe' });
  await expect(filaIg.locator('.que-hace')).toContainText('Habla de «Octubre redes»');
  await expect(page.locator('li.fila', { hasText: '@Renaser Consulting' }).locator('.que-hace')).toContainText('Sin elegir: no contesta mensajes');
  const ig = page.getByRole('switch', { name: 'Cuenta @renaser.pe' });
  await ig.click();
  await expect(page.getByText('@renaser.pe quedó apagada: no responderá a nadie.')).toBeVisible();
  await expect(ig).toHaveAttribute('aria-checked', 'false');
  await page.screenshot({ path: `${CAPTURAS}/02-cuenta-apagada.png` });
  await ig.click();
  await expect(ig).toHaveAttribute('aria-checked', 'true');

  // --- Reglas: crear
  await page.getByRole('button', { name: 'Reglas', exact: true }).click();
  await expect(page.getByText('Todavía no hay reglas')).toBeVisible();
  await page.getByRole('button', { name: 'Crear la primera regla' }).click();
  const editor = page.locator('form.editor');
  await expect(editor).toBeVisible();

  // primero sin llenar: avisa en llano
  await editor.getByRole('button', { name: 'Crear regla' }).click();
  await expect(editor.getByText('Elige la cuenta donde publicaron.')).toBeVisible();
  await expect(editor.getByText('Escribe al menos una palabra')).toBeVisible();

  await editor.locator('select').nth(0).selectOption({ label: 'Instagram · @renaser.pe' });
  await editor.locator('select').nth(1).selectOption({ label: 'Reel del 12/10: cómo cobrar tu primer cliente' });
  await editor.getByLabel('Palabras (sepáralas con comas)').fill('catálogo, precio');
  await editor.getByLabel('No responder si dice (opcional)').fill('no quiero');
  await editor.getByLabel(/Respuestas \(una por renglón/).fill('¡Te lo enviamos por mensaje privado!\nRevisa tus mensajes, ya te escribimos.');
  await editor.locator('textarea').nth(1).fill('Hola, gracias por escribirnos. Aquí tienes el catálogo de octubre.');
  await editor.getByPlaceholder('Ir a WhatsApp').fill('Ir a WhatsApp');
  // Spec 016: la campaña es «la de cada cuenta» por defecto; esta regla elige una en especial.
  await expect(editor.getByRole('radio', { name: /^La de cada cuenta/ })).toBeChecked();
  await editor.getByRole('radio', { name: /^Una en especial/ }).check();
  await editor.getByRole('combobox', { name: /^Campaña/ }).selectOption({ label: 'Octubre redes' });
  await editor.getByLabel('Etiqueta (opcional)').fill('reel-catalogo');
  await expect(editor.getByRole('region', { name: 'Así se verá' })).toContainText('CATÁLOGO');
  await page.screenshot({ path: `${CAPTURAS}/03-editor-regla.png`, fullPage: true });

  // --- Simulador: tres ejemplos
  const probar = async (texto: string) => {
    await editor.getByLabel('Comentario de ejemplo').fill(texto);
    await editor.getByRole('button', { name: 'Probar' }).click();
  };
  await probar('Catálogo!!! 😍');
  await expect(editor.getByText('Coincide')).toBeVisible();
  await expect(editor.getByText('Mensaje privado').last()).toBeVisible();
  await probar('no quiero catálogo');
  await expect(editor.getByText('Tenía una de las palabras que la regla pide no atender.')).toBeVisible();
  await probar('hola buenas');
  await expect(editor.getByText('El comentario no tenía ninguna de las palabras de la regla.')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/04-simulador.png`, fullPage: true });

  await editor.getByRole('button', { name: 'Crear regla' }).click();
  await expect(page.getByText('La regla quedó creada.')).toBeVisible();
  await expect(page.getByText('«catálogo», «precio»')).toBeVisible();
  const creada = crm.pedidos.find((p) => p.metodo === 'POST' && p.url === `${BASE}/reglas`)!.cuerpo as Record<string, any>;
  expect(creada.publicacionExterna).toBe('m1');
  expect(creada.palabras).toEqual(['catálogo', 'precio']);
  expect(creada.excluir).toEqual(['no quiero']);
  expect(creada.modo).toBe('PALABRA_EXACTA');
  expect(creada.variaciones).toHaveLength(2);
  const tipos = creada.acciones.map((a: { tipo: string }) => a.tipo);
  expect(tipos).toEqual(['RESPONDER_PUBLICO', 'ENVIAR_DM', 'PASAR_A_WHATSAPP', 'ETIQUETAR']);
  expect(creada.acciones.find((a: { tipo: string }) => a.tipo === 'PASAR_A_WHATSAPP').texto).toBe('Ir a WhatsApp');
  expect(creada.campanaModo).toBe('EXPLICITA');
  expect(creada.campanaId).toBe('camp1');
  await page.screenshot({ path: `${CAPTURAS}/05-reglas.png` });

  // --- Registro: el porqué en palabras y sin reenvío ciego
  await page.getByRole('button', { name: 'Registro', exact: true }).click();
  await expect(page.getByText('Por qué: Tenía una de las palabras que la regla pide no atender.')).toBeVisible();
  await expect(page.getByText('No sabemos si el mensaje salió')).toBeVisible();
  await expect(page.getByRole('button', { name: /reenviar/i })).toHaveCount(0);
  await page.screenshot({ path: `${CAPTURAS}/06-registro.png`, fullPage: true });

  // --- Salud de todas las cuentas
  await page.getByRole('button', { name: 'Salud', exact: true }).click();
  await expect(page.getByText('1 de 3 cuentas están bien. 2 necesitan atención.')).toBeVisible();
  await expect(page.getByText('Descansando por el tope de mensajes')).toBeVisible();
  await expect(page.getByText('Hay que volver a conectarla')).toBeVisible();
  await expect(page.getByText('Instagram dice que cambiaron la contraseña.')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/07-salud.png`, fullPage: true });

  // --- Embudo por publicación
  await page.getByRole('button', { name: 'Embudo', exact: true }).click();
  await expect(page.getByText('Pasaron a WhatsApp').first()).toBeVisible();
  await expect(page.getByText('171 de 482')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/08-embudo.png`, fullPage: true });

  // --- Enlace y QR
  await page.getByRole('button', { name: 'Enlace y QR', exact: true }).click();
  await page.locator('app-auto-puente select').first().selectOption({ label: 'Octubre redes' });
  await expect(page.getByRole('img', { name: /Código QR/ })).toBeVisible();
  await expect(page.getByText('Todavía no hay conteo de entradas')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/09-enlace-qr.png`, fullPage: true });
});

test('la Bandeja distingue las conversaciones de una red y no ofrece escribir con la ventana cerrada', async ({ page }) => {
  const crm = crmDeMentira(page);
  await crm.instalar();
  await entrarEnLaConsola(page);
  await page.goto('/conversaciones?pestana=bandeja&vista=todas');

  // Desde #30 el chip dice la red abreviada y NUESTRA cuenta («IG · @renaser.pe») y la fila lleva el @ de la persona.
  const filaIg = page.locator('.cv-fila', { hasText: 'IG · @renaser.pe' });
  await expect(filaIg).toBeVisible();
  await expect(filaIg.locator('.cv-fila-titulo')).toHaveText('@rosa_ig');
  await page.screenshot({ path: `${CAPTURAS}/10-bandeja-chip.png` });

  await abrirMasFiltros(page);
  await page.getByLabel('Red', { exact: true }).selectOption('instagram');
  await expect(page.locator('.cv-fila')).toHaveCount(1);
  // Con Instagram elegido aparece «Cuenta»: cada cuenta de la red ve solo sus conversaciones (filtro del servidor).
  const cuenta = page.getByLabel('Cuenta', { exact: true });
  await cuenta.selectOption({ label: '@escuela.renaser' });
  await expect(page.locator('.cv-fila')).toHaveCount(0);
  await expect(page.getByText('Todavía no hay conversaciones de @escuela.renaser.')).toBeVisible();
  await cuenta.selectOption({ label: '@renaser.pe' });
  await expect(filaIg).toBeVisible();
  await expect(page.locator('.cv-fila')).toHaveCount(1);
  expect(crm.pedidos.some((p) => p.url.startsWith('/api/bandeja/conversaciones?') && p.url.includes('red=INSTAGRAM') && p.url.includes('cuenta=c1'))).toBe(true);
  await page.getByLabel('Red', { exact: true }).selectOption('');
  await expect(cuenta).toHaveCount(0);

  await filaIg.click();
  await abrirFicha(page);
  await expect(page.locator('.vino-de')).toContainText('Vino de un comentario');
  await expect(page.locator('.vino-de')).toContainText('@renaser.pe');
  await expect(page.locator('.vino-de')).toContainText('una publicación de la cuenta');
  await expect(page.locator('app-responder .cerrada')).toContainText('Instagram no permite escribirle');
  await expect(page.locator('app-responder textarea')).toHaveCount(0);
  await page.screenshot({ path: `${CAPTURAS}/11-bandeja-vino-de.png` });
});

test('Ajustes muestra «Redes: límites y avisos»', async ({ page }) => {
  const crm = crmDeMentira(page);
  await crm.instalar();
  await entrarEnLaConsola(page);
  await page.goto('/ajustes');
  await expect(page.getByRole('heading', { name: 'Redes: límites y avisos' })).toBeVisible();
  await expect(page.getByText('Instagram · @renaser.pe')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/12-ajustes-limites.png` });
});
