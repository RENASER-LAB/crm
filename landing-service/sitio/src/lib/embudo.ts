/**
 * Etapas del embudo en el navegador (contratos/src/embudo.ts). Va como texto (ES5, sin dependencias)
 * porque se pega dentro del script de seguimiento. Se prueba en test/embudo.test.ts.
 *
 * Recibe (window, document, etapas, tipo de página, sessionStorage, crm, utm) y devuelve `etapa(disparador)`,
 * que queda en `window.rn.etapa` para el registro (paso:<n>, registro, califico). Cada etapa va una sola vez
 * por sesión del navegador como `fbq('trackCustom', 'Etapa_<prefijo>_<Nombre>', {etapa, orden, de})`.
 *
 * Con `crm` ({url, codigo, v}: la landing está publicada en el CRM, en /l/<código>/v<n>/), la etapa también va al
 * CRM con `sendBeacon` (sale aunque la página cambie), para el recorrido de la consola: un id de visita al azar
 * (sessionStorage), la etapa y las UTM. Nada de la persona. En vista previa `crm` llega null. Abierta con el enlace de
 * prueba del paso 6 (`?renaser_prueba=`, specs/033), cada etapa va con `prueba: true` y no entra en las cifras.
 *
 * - `entro`: al cargar la landing, una variante o el cuestionario.
 * - `seccion:<id>`: la sección `[data-seccion="<id>"]` estuvo un segundo en la franja del medio de la
 *   pantalla (sirve igual para una sección corta que para una muy alta). Si la página llega al final y la
 *   sección se ve, también cuenta: las últimas secciones a veces no alcanzan el medio.
 * - `bajo:<n>`: bajó el n % de lo que se puede bajar en la landing.
 * - `formulario`: lo primero que escribe o elige dentro de `[data-kit="registro"]`.
 * - Los `clic:*` los avisa el manejador de clics del seguimiento.
 */
export const EMBUDO_JS = `function(w,d,E,tipo,ss,crm,utm){
var pr=(function(){try{var m=(w.location.search.match(/[?&]renaser_prueba=([A-Za-z0-9_-]{1,64})(&|$)/)||[])[1];if(m){ss('renaser_prueba',m);return true;}return /^[A-Za-z0-9_-]{1,64}$/.test(ss('renaser_prueba')||'');}catch(e){return false;}})();
var clave='rn-etapas'+(pr?'-prueba':'')+(crm?':'+crm.codigo:''),hechas,visita=null;try{hechas=JSON.parse(ss(clave)||'[]')||[];}catch(e){hechas=[];}
function azar(){var c=w.crypto;if(c&&c.randomUUID)return c.randomUUID();var h='';for(var i=0;i<32;i++)h+=Math.floor(Math.random()*16).toString(16);return h.slice(0,8)+'-'+h.slice(8,12)+'-4'+h.slice(13,16)+'-'+'89ab'.charAt(Math.floor(Math.random()*4))+h.slice(17,20)+'-'+h.slice(20);}
function alCrm(s){if(!crm)return;if(!visita){var cv=pr?'rn-visita-prueba':'rn-visita';visita=ss(cv)||azar();ss(cv,visita);}
var cuerpo=JSON.stringify({v:crm.v,visita:visita,evento:s.e,nombre:s.n,orden:s.o,disparador:s.d,utm:utm||{},prueba:pr||undefined});
try{if(w.navigator&&w.navigator.sendBeacon&&w.navigator.sendBeacon(crm.url,cuerpo))return;}catch(e){}
try{if(w.fetch)w.fetch(crm.url,{method:'POST',body:cuerpo,keepalive:true,headers:{'Content-Type':'text/plain'}}).catch(function(){});}catch(e){}}
function etapa(x){for(var i=0;i<E.length;i++){var s=E[i];if(s.d!==x||hechas.indexOf(s.e)>=0)continue;hechas.push(s.e);ss(clave,JSON.stringify(hechas));w.fbq('trackCustom',s.e,{etapa:s.n,orden:s.o,de:E.length});alCrm(s);}}
function hay(p){for(var i=0;i<E.length;i++)if(E[i].d.indexOf(p)===0)return true;return false;}
function listo(f){if(d.readyState==='loading')d.addEventListener('DOMContentLoaded',f);else f();}
var landing=tipo==='landing';
if(landing||tipo==='registro')etapa('entro');
if(hay('formulario')){var empezo=function(ev){var t=ev.target;if(!t||!t.closest||!t.closest('[data-kit="registro"]'))return;etapa('formulario');d.removeEventListener('input',empezo,true);d.removeEventListener('change',empezo,true);};d.addEventListener('input',empezo,true);d.addEventListener('change',empezo,true);}
if(!landing)return etapa;
var ids={},marcas=[],vistos=[];
for(var i=0;i<E.length;i++){var m=/^seccion:(.+)$/.exec(E[i].d);if(m)ids[m[1]]=1;m=/^bajo:(\\d+)$/.exec(E[i].d);if(m)marcas.push(+m[1]);}
function vio(el){if(el.__rnVisto)return;el.__rnVisto=1;etapa('seccion:'+el.getAttribute('data-seccion'));}
function medir(){var alto=d.documentElement.scrollHeight,vh=w.innerHeight||0,y=w.scrollY||w.pageYOffset||0,se=alto-vh;var p=se>0?y/se*100:100;
for(var i=0;i<marcas.length;i++)if(p>=marcas[i]-1)etapa('bajo:'+marcas[i]);
if(p>=98)for(var j=0;j<vistos.length;j++){var r=vistos[j].getBoundingClientRect();if(r.top<vh&&r.bottom>0)vio(vistos[j]);}}
listo(function(){
if(w.IntersectionObserver){var io=new w.IntersectionObserver(function(en){for(var i=0;i<en.length;i++){var x=en[i],el=x.target;
if(x.isIntersecting){if(!el.__rnT)el.__rnT=setTimeout(function(el){return function(){vio(el);io.unobserve(el);};}(el),1000);}
else if(el.__rnT){clearTimeout(el.__rnT);el.__rnT=0;}}},{rootMargin:'-45% 0px -45% 0px',threshold:0});
var els=d.querySelectorAll('[data-seccion]');for(var k=0;k<els.length;k++)if(ids[els[k].getAttribute('data-seccion')]){vistos.push(els[k]);io.observe(els[k]);}}
if(marcas.length||vistos.length){var pend=false,luego=function(){pend=false;medir();};w.addEventListener('scroll',function(){if(pend)return;pend=true;if(w.requestAnimationFrame)w.requestAnimationFrame(luego);else setTimeout(luego,50);},{passive:true});if(marcas.length)medir();}
});
return etapa;
}`;
