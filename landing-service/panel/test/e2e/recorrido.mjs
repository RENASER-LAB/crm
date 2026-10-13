// Recorrido de punta a punta del panel con el generador simulado.
// Uso: node test/e2e/recorrido.mjs http://localhost:8799 <carpeta-capturas>
import { chromium } from 'playwright';
import { writeFileSync } from 'node:fs';

const [base = 'http://localhost:8799', capturas = '/tmp'] = process.argv.slice(2);
const navegador = await chromium.launch({ executablePath: `${process.env.HOME}/.cache/ms-playwright/chromium-1234/chrome-linux64/chrome` });
const pagina = await navegador.newPage({ viewport: { width: 390, height: 844 } });
const errores = [];
pagina.on('pageerror', e => errores.push(e.message));
pagina.on('console', m => m.type() === 'error' && !/404/.test(m.text()) && errores.push(m.text()));
const paso = async (n, f) => { try { await f(); console.log('✓', n); } catch (e) { console.log('✗', n, e.message.split('\n')[0]); await pagina.screenshot({ path: `${capturas}/e2e-fallo.png`, fullPage: true }); throw e; } };
const foto = Buffer.from('ffd8ffe000104a46494600010100000100010000ffdb004300080606070605080707070909080a0c140d0c0b0b0c1912130f141d1a1f1e1d1a1c1c20242e2720222c231c1c2837292c30313434341f27393d38323c2e333432ffc0000b080001000101011100ffc4001f0000010501010101010100000000000000000102030405060708090a0bffc400b5100002010303020403050504040000017d01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25262728292a3435363738393a434445464748494a535455565758595a636465666768696a737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9faffda0008010100003f00fbfcffd9', 'hex');
const futuro = new Date(Date.now() + 40 * 864e5).toISOString().slice(0, 10);

await pagina.goto(base);
await paso('abre Mis eventos', () => pagina.getByRole('heading', { name: 'Crea las páginas de tu próximo evento' }).waitFor());
await paso('el paso 1 marca lo que falta', async () => {
  await pagina.getByRole('button', { name: /Nuevo evento/ }).click();
  await pagina.getByRole('button', { name: 'Siguiente' }).click();
  if (await pagina.locator('.err').count() < 3) throw new Error('no marcó los errores');
});
await paso('llena el evento (la hora de término se llena sola)', async () => {
  await pagina.fill('#nombre', 'Alquimia para Crear Riqueza');
  await pagina.fill('#f0', futuro);
  await pagina.fill('#h0', '18:00');
  if (await pagina.inputValue('#hf0') !== '21:00') throw new Error('no completó la hora de término');
  await pagina.fill('#l0', 'Teatro Fénix');
  await pagina.getByRole('button', { name: 'Siguiente' }).click();
  await pagina.getByRole('heading', { name: '¿Cómo se registra la gente?' }).waitFor();
});
await paso('elige cuestionario con filtro desde la plantilla de Alquimia', async () => {
  await pagina.getByRole('button', { name: /Cuestionario en una página aparte/ }).click();
  await pagina.getByRole('button', { name: 'Como el de Alquimia' }).click();
  await pagina.getByText(/pasos · \d+ preguntas/).waitFor();
});
await paso('edita una pregunta y la vista previa se actualiza en vivo', async () => {
  await pagina.getByRole('button', { name: 'Editar preguntas' }).click();
  await pagina.getByRole('heading', { name: 'Editar preguntas' }).waitFor();
  await pagina.fill('#ed-t', 'Solicita tu lugar en {ciudad}');
  await pagina.locator('#ed-prev').getByText('Solicita tu lugar en Arequipa').waitFor();
  await pagina.getByRole('button', { name: 'Guardar preguntas' }).click();
  await pagina.getByRole('heading', { name: '¿Cómo se registra la gente?' }).waitFor();
  await pagina.getByRole('button', { name: 'Siguiente' }).click();
});
await paso('sube una foto de Kelin', async () => {
  await pagina.locator('input[data-file="kelin"]').setInputFiles({ name: 'kelin.jpg', mimeType: 'image/jpeg', buffer: foto });
  await pagina.locator('[data-drop="kelin"] .thumb img').first().waitFor();
  await pagina.getByRole('button', { name: /Crear más fotos con IA/ }).first().click();
  await pagina.getByText('Falta la clave de OpenAI en el servidor.').waitFor();
  await pagina.screenshot({ path: `${capturas}/e2e-3-fotos.png`, fullPage: true });
  await pagina.getByRole('button', { name: 'Siguiente' }).click();
});
await paso('secciones: cifras y testimonios en gris con su motivo', async () => {
  await pagina.getByText('No hay cifras aprobadas. Apruébalas en Marca.').waitFor();
  await pagina.getByRole('button', { name: 'Revisar' }).click();
  await pagina.getByRole('heading', { name: 'Todo listo para crear' }).waitFor();
  await pagina.screenshot({ path: `${capturas}/e2e-5-resumen.png`, fullPage: true });
});
await paso('crea las páginas y sigue el progreso hasta el resultado', async () => {
  await pagina.getByRole('button', { name: 'Crear páginas' }).click();
  await pagina.getByText('Creando páginas').waitFor();
  await pagina.getByRole('tab', { name: 'Cuestionario' }).waitFor({ timeout: 20000 });
  const marco = pagina.frameLocator('#marco iframe');
  await marco.getByText(/Página de muestra del simulador/).waitFor();
  await pagina.getByRole('tab', { name: 'Cuestionario' }).click();
  await marco.getByText('Aquí va el cuestionario por pasos.').waitFor();
  await pagina.screenshot({ path: `${capturas}/e2e-6-resultado.png` });
});
await paso('pide cambios y aparece la versión anterior', async () => {
  await pagina.getByRole('button', { name: 'Pedir cambios' }).click();
  await pagina.fill('#cambio-txt', 'Más foto del público arriba');
  await pagina.getByRole('button', { name: 'Enviar' }).click();
  await pagina.getByRole('button', { name: 'Versión 1', exact: true }).waitFor({ timeout: 20000 });
  await pagina.getByRole('button', { name: 'Versión 1', exact: true }).click();
  await pagina.frameLocator('#marco iframe').getByText(/versión 1/).waitFor();
});
await paso('escritorio: el marco se agranda', async () => {
  await pagina.setViewportSize({ width: 1366, height: 860 });
  await pagina.getByRole('button', { name: 'Escritorio' }).click();
  const ancho = await pagina.locator('#marco').evaluate(e => e.getBoundingClientRect().width);
  if (ancho < 900) throw new Error(`marco de ${ancho}px`);
  await pagina.screenshot({ path: `${capturas}/e2e-7-escritorio.png` });
  await pagina.setViewportSize({ width: 390, height: 844 });
});
await paso('Mis eventos muestra la versión 2 y duplicar copia sin fechas', async () => {
  await pagina.getByRole('button', { name: 'Ir a Mis eventos' }).click();
  await pagina.getByText('Listo · versión 2').waitFor();
  await pagina.getByRole('button', { name: 'Más acciones' }).first().click();
  await pagina.getByRole('button', { name: 'Duplicar' }).click();
  await pagina.getByRole('heading', { name: '¿De qué evento se trata?' }).waitFor();
  if (await pagina.inputValue('#nombre') !== 'Alquimia para Crear Riqueza' || await pagina.inputValue('#f0') !== '') throw new Error('no duplicó bien');
});
await paso('Marca: aprobar una cifra la habilita en el paso 4', async () => {
  await pagina.getByRole('button', { name: 'Marca' }).click();
  await pagina.locator('input[data-mkb="cifras.0.aprobada"]').check();
  await pagina.getByRole('button', { name: 'Guardar marca' }).click();
  await pagina.getByText('Marca guardada.').waitFor();
  await pagina.screenshot({ path: `${capturas}/e2e-8-marca.png`, fullPage: true });
});
const ancho = await pagina.evaluate(() => document.documentElement.scrollWidth);
console.log('scroll horizontal:', ancho > 390 ? `sí (${ancho}px)` : 'no', '| errores JS:', JSON.stringify(errores));
writeFileSync(`${capturas}/e2e-resultado.json`, JSON.stringify({ errores, ancho }));
await navegador.close();
if (errores.length) process.exit(1);
