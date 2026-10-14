/**
 * Link de pago de Hotmart con el origen de la visita. Va como texto (ES5, sin dependencias) porque se
 * pega dentro del script de seguimiento, que corre antes que todo. Se prueba en link-pago.test.ts.
 *
 * Al link del checkout le suma, sin pisar lo que ya trae:
 * - `src`: el id del evento. Hotmart lo devuelve en el webhook (purchase.origin.src) y así el CRM sabe
 *   de qué evento es la compra.
 * - `sck`: la página y la campaña ("landing_facebook_alquimia_anuncio-3"), para los reportes de Hotmart.
 * - las UTM y el `fbclid` del anuncio, para que el Pixel que corre en el checkout atribuya la compra.
 * - `name`, `email` y `phonenumber` del registro (si los hay), para que el checkout ya los tenga escritos y
 *   el CRM encuentre la compra por el mismo teléfono o correo.
 * Los links que no son de Hotmart (Niubiz) quedan igual.
 */
export const LINK_PAGO_JS = `function(h,o){
if(!/^https:\\/\\/([a-z0-9-]+\\.)*hotmart\\.com(\\/|$|\\?)/i.test(h||''))return h;
try{
var u=new URL(h),p=u.searchParams,utm=o.utm||{};
function poner(k,v,n){if(v&&!p.get(k))p.set(k,n?String(v).slice(0,n):String(v));}
poner('src',o.evento,100);
poner('sck',[o.pagina,utm.source,utm.campaign,utm.content].filter(Boolean).join('_').replace(/[^A-Za-z0-9_.-]+/g,'-'),100);
['source','medium','campaign','content','term'].forEach(function(k){poner('utm_'+k,utm[k],100);});
poner('fbclid',o.fbclid);
var c=o.comprador||{};poner('name',c.nombre,100);poner('email',c.email,100);poner('phonenumber',c.telefono,20);
return u.toString();
}catch(e){return h;}
}`;
