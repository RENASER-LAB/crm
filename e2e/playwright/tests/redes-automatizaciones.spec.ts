import { expect, test, type Page, type Route } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { entrarEnLaConsola } from './consola';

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

interface Cuenta { id: string; red: string; usuario: string; estado: string; modo_prueba?: boolean; reanuda_en?: string; limites?: object }

function crmDeMentira(page: Page) {
  const cuentas: Cuenta[] = [
    { id: 'c1', red: 'instagram', usuario: 'renaser.pe', estado: 'ACTIVA', limites: { privada_h: 100, dm_h: 200, publica_h: 60 } },
    { id: 'c2', red: 'facebook', usuario: 'Renaser Consulting', estado: 'LIMITADA', reanuda_en: new Date(AHORA + 25 * 60_000).toISOString(), limites: { privada_h: 100, dm_h: 200, publica_h: 60 } },
    { id: 'c3', red: 'instagram', usuario: 'escuela.renaser', estado: 'REQUIERE_RECONEXION' },
  ];
  const reglas: Record<string, unknown>[] = [];
  const pedidos: { metodo: string; url: string; cuerpo: unknown }[] = [];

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
            return json(r, { cuenta_id: c.id, token: { estado: 'INVALIDO' }, webhook: { suscrito: true, ultimo_evento_en: iso(300) }, cola: { pendientes: 0 }, ultimo_error: { texto: 'Instagram dice que cambiaron la contraseña.', en: iso(240) }, latido_en: iso(1) });
          }
          return json(r, {
            cuenta_id: c.id, token: { estado: 'OK', vence_en: '2026-12-01T00:00:00Z' }, webhook: { suscrito: true, ultimo_evento_en: iso(3) },
            cola: { pendientes: c.estado === 'LIMITADA' ? 41 : 2 },
            cupo: { privada: { usados: c.estado === 'LIMITADA' ? 100 : 12, tope: 100 }, dm: { usados: 7, tope: 200 }, publica: { usados: 3, tope: 60 } },
            ultimo_error: null, latido_en: iso(1),
          });
        }
        if (ruta === `${BASE}/publicaciones`) return json(r, [{ id: 'm1', titulo: 'Reel del 12/10: cómo cobrar tu primer cliente', tipo: 'reel' }, { id: 'm2', titulo: 'Foto del taller de Lima' }]);
        if (ruta === `${BASE}/reglas` && metodo === 'GET') return json(r, reglas);
        if (ruta === `${BASE}/reglas` && metodo === 'POST') {
          const nueva = { id: `r${reglas.length + 1}`, campana_nombre: null, ...(cuerpo as object) };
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
            { id: 'i1', ocurrio_en: iso(4), cuenta_usuario: 'renaser.pe', persona: 'maria_lima', texto: 'Catálogo!!! 😍', publicacion_titulo: 'Reel del 12/10: cómo cobrar tu primer cliente', resultado: 'COINCIDIO', motivo: 'COINCIDIO', pierna_publica: 'ENVIADA', pierna_privada: 'ENVIADA' },
            { id: 'i2', ocurrio_en: iso(11), cuenta_usuario: 'renaser.pe', persona: 'jose.ramirez', texto: 'no quiero catálogo, gracias', publicacion_titulo: 'Reel del 12/10: cómo cobrar tu primer cliente', resultado: 'IGNORADO', motivo: 'EXCLUIDO', pierna_publica: 'SALTADA', pierna_privada: 'SALTADA' },
            { id: 'i3', ocurrio_en: iso(35), cuenta_usuario: 'renaser.pe', persona: 'lucia.v', texto: 'precio?', publicacion_titulo: 'Foto del taller de Lima', resultado: 'COINCIDIO', motivo: 'INCIERTO', pierna_publica: 'ENVIADA', pierna_privada: 'INCIERTA' },
          ]);
        }
        if (ruta === `${BASE}/embudo`) return json(r, { etapas: [{ etapa: 'COMENTARIO', personas: 482 }, { etapa: 'DM', personas: 455 }, { etapa: 'WHATSAPP', personas: 171 }, { etapa: 'INSCRIPCION', personas: 38 }, { etapa: 'ASISTENCIA', personas: 21 }] });
        if (ruta === `${BASE}/puente`) return json(r, { enlace: 'https://wa.me/51999888777?text=Hola%20(c%3Aoct-redes)', qr_png: PNG_1X1, entradas: 64 });

        if (ruta.startsWith('/api/admin/eventos') && ruta.endsWith('/campanas')) return json(r, [{ id: 'camp1', eventoId: 'e1', nombre: 'Octubre redes', codigo: 'oct-redes', estado: 'ACTIVA', variantes: [], diaEventoId: null, inscripcionWhatsappDelEvento: true, saludoWa: null }]);
        if (ruta === '/api/admin/eventos' || ruta === '/api/eventos') return json(r, [{ id: 'e1', nombre: 'Taller de octubre' }]);

        // Bandeja (spec 011) con una conversación que viene de Instagram
        if (ruta === '/api/bandeja/conversaciones') {
          return json(r, {
            items: [
              { conversation_id: '0192a000-0000-7000-8000-000000000001', interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 3, pending: true, window_until: new Date(AHORA + 20 * 3_600_000).toISOString(), last_activity: iso(6), contacto: { id: 'k1', nombre: 'Rosa Quispe' } },
              { conversation_id: '0192a000-0000-7000-8000-000000000002', interlocutor: 'ig-77', state: 'TOMADA', responsable: 'CONSOLA', revision: 5, pending: false, window_until: new Date(AHORA - 3 * 3_600_000).toISOString(), last_activity: iso(190), contacto: null, canal: 'instagram', red: { red: 'instagram', usuario: 'renaser.pe' }, origen: { tipo: 'comentario', comentario: 'CATÁLOGO', publicacion_titulo: 'Reel del 12/10', regla_nombre: 'Catálogo octubre', ocurrio_en: iso(200) } },
            ],
            next_cursor: null,
          });
        }
        if (/^\/api\/bandeja\/conversaciones\/[^/]+\/mensajes$/.test(ruta)) return json(r, { items: [{ message_id: 'm-1', sequence: 1, direction: 'ENTRANTE', content: { type: 'text', text: { body: 'CATÁLOGO' } }, occurred_at: iso(200), source: 'INSTAGRAM' }], next_cursor: null });
        if (ruta === '/api/bandeja/estado') return json(r, { available: true });
        if (ruta === '/api/bandeja/pendientes') return json(r, { total: 1, items: [] });

        return metodo === 'GET' ? json(r, []) : json(r, {});
      });
    },
  };
}

// PNG de 1x1 píxel (el QR de verdad lo dibuja el CRM).
const PNG_1X1 = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==';

test.use({ viewport: { width: 1366, height: 820 } });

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
  const ig = page.getByRole('switch', { name: 'Cuenta @renaser.pe' });
  await ig.click();
  await expect(page.getByText('@renaser.pe quedó apagada: no responderá a nadie.')).toBeVisible();
  await expect(ig).toHaveAttribute('aria-checked', 'false');
  await page.screenshot({ path: `${CAPTURAS}/02-cuenta-apagada.png` });
  await ig.click();
  await expect(ig).toHaveAttribute('aria-checked', 'true');

  // --- Reglas: crear
  await page.getByRole('tab', { name: 'Reglas' }).click();
  await expect(page.getByText('Todavía no hay reglas')).toBeVisible();
  await page.getByRole('button', { name: 'Crear la primera regla' }).click();
  const editor = page.locator('form.editor');
  await expect(editor).toBeVisible();

  // primero sin llenar: avisa en llano
  await editor.getByRole('button', { name: 'Crear regla' }).click();
  await expect(editor.getByText('Elige la cuenta donde publicaron.')).toBeVisible();
  await expect(editor.getByText('Escribe al menos una palabra')).toBeVisible();

  await editor.getByLabel('Cuenta', { exact: true }).selectOption({ label: 'Instagram · @renaser.pe' });
  await editor.getByLabel('Publicación', { exact: true }).selectOption({ label: 'Reel del 12/10: cómo cobrar tu primer cliente' });
  await editor.getByLabel('Palabras (sepáralas con comas)').fill('catálogo, precio');
  await editor.getByLabel('No responder si dice (opcional)').fill('no quiero');
  await editor.getByLabel(/Respuestas \(una por renglón/).fill('¡Te lo enviamos por mensaje privado!\nRevisa tus mensajes, ya te escribimos.');
  await editor.getByLabel('Mensaje privado', { exact: true }).fill('Hola, gracias por escribirnos. Aquí tienes el catálogo de octubre.');
  await editor.getByLabel('Texto del botón (opcional)').fill('Ir a WhatsApp');
  await editor.getByLabel('Campaña (opcional)').selectOption({ label: 'Octubre redes' });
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
  expect(creada.publicacion_externa).toBe('m1');
  expect(creada.parametros).toEqual({ palabras: ['catálogo', 'precio'], modo: 'PALABRA_EXACTA', excluir: ['no quiero'] });
  expect(creada.variaciones).toHaveLength(2);
  expect(creada.acciones.map((a: { tipo: string }) => a.tipo)).toContain('ENVIAR_DM');
  expect(creada.acciones.find((a: { tipo: string }) => a.tipo === 'ENVIAR_DM').boton.titulo).toBe('Ir a WhatsApp');
  await page.screenshot({ path: `${CAPTURAS}/05-reglas.png` });

  // --- Registro: el porqué en palabras y sin reenvío ciego
  await page.getByRole('tab', { name: 'Registro' }).click();
  await expect(page.getByText('Por qué: Tenía una de las palabras que la regla pide no atender.')).toBeVisible();
  await expect(page.getByText('No sabemos si el mensaje privado salió')).toBeVisible();
  await expect(page.getByRole('button', { name: /reenviar/i })).toHaveCount(0);
  await page.screenshot({ path: `${CAPTURAS}/06-registro.png`, fullPage: true });

  // --- Salud de todas las cuentas
  await page.getByRole('tab', { name: 'Salud' }).click();
  await expect(page.getByText('1 de 3 cuentas están bien. 2 necesitan atención.')).toBeVisible();
  await expect(page.getByText('Descansando por el tope de mensajes')).toBeVisible();
  await expect(page.getByText('El permiso ya no sirve')).toBeVisible();
  await expect(page.getByText('Instagram dice que cambiaron la contraseña.')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/07-salud.png`, fullPage: true });

  // --- Embudo por publicación
  await page.getByRole('tab', { name: 'Embudo' }).click();
  await expect(page.getByText('Pasaron a WhatsApp').first()).toBeVisible();
  await expect(page.getByText('171 de 482')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/08-embudo.png`, fullPage: true });

  // --- Enlace y QR
  await page.getByRole('tab', { name: 'Enlace y QR' }).click();
  await page.getByLabel('Campaña', { exact: true }).selectOption({ label: 'Octubre redes' });
  await expect(page.getByRole('img', { name: /Código QR/ })).toBeVisible();
  await expect(page.getByText('personas entraron por este enlace')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/09-enlace-qr.png`, fullPage: true });
});

test('la Bandeja distingue las conversaciones de una red y no ofrece escribir con la ventana cerrada', async ({ page }) => {
  const crm = crmDeMentira(page);
  await crm.instalar();
  await entrarEnLaConsola(page);
  await page.goto('/conversaciones?pestana=bandeja&vista=todas');

  const filaIg = page.locator('.cv-fila', { hasText: 'Instagram · @renaser.pe' });
  await expect(filaIg).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/10-bandeja-chip.png` });

  await page.getByLabel('Red', { exact: true }).selectOption('instagram');
  await expect(page.locator('.cv-fila')).toHaveCount(1);
  await page.getByLabel('Red', { exact: true }).selectOption('');

  await filaIg.click();
  await expect(page.locator('.vino-de')).toContainText('Vino de un comentario');
  await expect(page.locator('.vino-de')).toContainText('«CATÁLOGO»');
  await expect(page.locator('.vino-de')).toContainText('Catálogo octubre');
  await expect(page.locator('.sin-responder')).toContainText('Instagram no permite escribirle');
  await expect(page.locator('app-responder')).toHaveCount(0);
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
