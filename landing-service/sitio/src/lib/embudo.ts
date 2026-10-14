/**
 * Etapas del embudo en el navegador (contratos/src/embudo.ts). Va como texto (ES5, sin dependencias)
 * porque se pega dentro del script de seguimiento. Se prueba en test/embudo.test.ts.
 *
 * Recibe (window, document, etapas, tipo de página, sessionStorage) y devuelve `etapa(disparador)`, que
 * queda en `window.rn.etapa` para el registro (paso:<n>, registro, califico). Cada etapa va una sola vez
 * por sesión del navegador como `fbq('trackCustom', 'Etapa_<prefijo>_<Nombre>', {etapa, orden, de})`.
 *
 * - `entro`: al cargar la landing, una variante o el cuestionario.
 * - `seccion:<id>`: la sección `[data-seccion="<id>"]` estuvo un segundo en la franja del medio de la
 *   pantalla (sirve igual para una sección corta que para una muy alta). Si la página llega al final y la
 *   sección se ve, también cuenta: las últimas secciones a veces no alcanzan el medio.
 * - `bajo:<n>`: bajó el n % de lo que se puede bajar en la landing.
 * - `formulario`: lo primero que escribe o elige dentro de `[data-kit="registro"]`.
 * - Los `clic:*` los avisa el manejador de clics del seguimiento.
 */
export const EMBUDO_JS = `function(w,d,E,tipo,ss){
var hechas;try{hechas=JSON.parse(ss('rn-etapas')||'[]')||[];}catch(e){hechas=[];}
function etapa(x){for(var i=0;i<E.length;i++){var s=E[i];if(s.d!==x||hechas.indexOf(s.e)>=0)continue;hechas.push(s.e);ss('rn-etapas',JSON.stringify(hechas));w.fbq('trackCustom',s.e,{etapa:s.n,orden:s.o,de:E.length});}}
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
