#!/usr/bin/env node
// Prueba MANUAL contra el sandbox de Niubiz (specs/022). No corre en la suite ni toca el CRM.
//
// Hace lo mismo que NiubizPasarela: pide el token, crea una orden de Pago Link por S/ 1.00 y la consulta por externalId.
// Sirve para comprobar que las credenciales de pruebas y las rutas siguen vigentes antes de afiliar al comercio real.
//
//   NIUBIZ_USUARIO=integraciones@niubiz.com.pe NIUBIZ_CLAVE=<clave de "Data para pruebas"> \
//   NIUBIZ_MERCHANT_ID=456879852 node tools/probar-niubiz-sandbox.mjs
//
// La clave de pruebas está publicada en https://desarrolladores.niubiz.com.pe/docs/data-para-pruebas-4 (no se copia aquí).
// Con un comercio real (producción) NO uses este script: crea órdenes de verdad.
// Opcional: NIUBIZ_URL_SEGURIDAD y NIUBIZ_URL_ORDENES para cambiar los hosts.

const usuario = process.env.NIUBIZ_USUARIO ?? 'integraciones@niubiz.com.pe';
const clave = process.env.NIUBIZ_CLAVE;
const merchant = process.env.NIUBIZ_MERCHANT_ID ?? '456879852';
const seguridad = (process.env.NIUBIZ_URL_SEGURIDAD ?? 'https://apisandbox.vnforappstest.com').replace(/\/$/, '');
const ordenes = (process.env.NIUBIZ_URL_ORDENES ?? 'https://apitestenv.vnforapps.com').replace(/\/$/, '');

if (!clave) {
  console.error('Falta NIUBIZ_CLAVE (la de pruebas está en la página "Data para pruebas" de Niubiz).');
  process.exit(2);
}
if (/apiprod/.test(seguridad + ordenes)) {
  console.error('Eso es producción: este script solo es para el sandbox.');
  process.exit(2);
}

async function paso(nombre, f) {
  try {
    const r = await f();
    console.log(`OK    ${nombre}`, r ?? '');
    return r;
  } catch (e) {
    console.error(`FALLO ${nombre}: ${e.message}`);
    process.exit(1);
  }
}

const token = await paso('token de seguridad', async () => {
  const r = await fetch(`${seguridad}/api.security/v1/security`, {
    headers: { Authorization: 'Basic ' + Buffer.from(`${usuario}:${clave}`).toString('base64') },
  });
  const t = (await r.text()).trim();
  if (r.status !== 201 || !t) throw new Error(`HTTP ${r.status} ${t.slice(0, 120)}`);
  return t;
});

const externalId = 'RN-PRUEBA' + Date.now().toString().slice(-6);
const vence = new Date(Date.now() + 24 * 3600 * 1000).toISOString().replace(/\.\d+Z$/, '-0000');
const cabeceras = { Authorization: token, 'Content-Type': 'application/json' };

const creada = await paso('crear la orden (S/ 1.00)', async () => {
  const r = await fetch(`${ordenes}/api.ordermgmt/api/v1/order/create/${merchant}`, {
    method: 'POST',
    headers: cabeceras,
    body: JSON.stringify({
      externalId,
      orderType: 'SINGLEPAY',
      description: 'Prueba RENASER ' + externalId,
      expirationDate: vence,
      amount: 1.0,
    }),
  });
  const j = await r.json().catch(() => ({}));
  if (r.status !== 200 || j.status !== 'PENDING') throw new Error(`HTTP ${r.status} ${JSON.stringify(j)}`);
  return { orderId: j.orderId, link: j.link };
});

await paso('consultar por externalId', async () => {
  const r = await fetch(`${ordenes}/api.ordermgmt/api/v1/order/query/${merchant}/external/${externalId}`, {
    headers: cabeceras,
  });
  const j = await r.json().catch(() => ({}));
  if (r.status !== 200) throw new Error(`HTTP ${r.status} ${JSON.stringify(j)}`);
  return { status: j.status, amount: j.amount, currencyId: j.currencyId, link: j.link };
});

console.log(`\nAbre el enlace para pagar con una tarjeta de pruebas de Niubiz: ${creada.link}`);
console.log('Luego vuelve a ejecutar la consulta para ver status COMPLETED.');
