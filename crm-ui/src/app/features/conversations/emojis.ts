/**
 * Los emojis del selector, con su nombre y otras palabras para buscarlos. Va aparte y se carga la primera vez que se abre: pesa más que
 * el resto del cuadro para escribir.
 *
 * Nombres y palabras: datos en español de Unicode CLDR (© Unicode, Inc., licencia Unicode-3.0, https://www.unicode.org/license.txt), más
 * algunas de aquí («yape», «canchita»). No están los de 2021 en adelante, que muchos equipos todavía no pintan, ni los tonos de piel.
 */
export interface Emoji {
  emoji: string;
  nombre: string;
  /** Todo lo que lo encuentra, sin tildes ni mayúsculas. */
  busca: string;
}
export interface GrupoEmojis {
  nombre: string;
  emojis: readonly Emoji[];
}

/** Sin tildes ni mayúsculas: «corazon» encuentra «corazón». */
export const llano = (t: string): string => t.normalize('NFD').replace(/\p{Mn}/gu, '').toLocaleLowerCase('es-PE').trim();

/** Un emoji por renglón: «emoji|nombre|otras palabras». */
const grupo = (nombre: string, texto: string): GrupoEmojis => ({
  nombre,
  emojis: texto.trim().split('\n').map((renglon) => {
    const [emoji, como, mas = ''] = renglon.split('|');
    return { emoji, nombre: como, busca: llano(como + ' ' + mas) };
  }),
});

export const GRUPOS_EMOJIS: readonly GrupoEmojis[] = [
  grupo('Caritas y personas', `
😀|cara feliz|sonrisa divertido sonriendo contento
😃|sonrisa con boca abierta|sonriendo risa divertido cara ojos grandes
😄|boca y ojos sonrientes|sonrisa ojo cara sonriendo abierta risa divertido
😁|cara y ojos sonrientes|sonrisa risa ojo radiante divertido
😆|sonrisa con boca abierta y ojos cerrados|risa cara sonriendo
😅|sonrisa y sudor frío|risa cara sonriendo boca abierta jaja nervios
🤣|cara llorando de risa|ojos cerrados carcajada revolviéndose sonrisa jaja jajaja
😂|cara llorando|risa lágrima felicidad jaja jajaja
🙂|cara sonriendo levemente|carita feliz sonrisa ligeramente leve
🙃|cara al revés
😉|cara con guiño|guiñando ojo
😊|cara alegre|carita feliz sonrisa rubor ojo feliz ojos sonrientes
😇|cara sonriendo con aureola|sonrisa halo ángel sonriente inocente
🥰|cara sonriendo con corazones|te amo enamorado enamorada amor adorar
😍|cara sonriendo con ojos de corazón|sonrisa amor
🤩|cara sonriendo con estrellas|sonrisa
😘|cara lanzando un beso|corazón manda besos
😗|cara dando un beso|besando
☺️|cara sonriente|sonrisa relajado contorno
😚|cara besando con los ojos cerrados|ojo cerrado beso
😙|cara besando con ojos sonrientes|sonrisa ojo beso sonriente
🥲|cara sonriente con lágrima|sonrisa orgulloso emocionado aliviado agradecido
😋|cara de broma|rico hambre delicioso saboreando comida sonriente
😛|cara sacando la lengua|sacar divertido broma
😜|cara sacando la lengua y guiñando un ojo|guiño sacar guiñar divertido broma
🤪|cara de loco|pequeño ojo grande
😝|cara con los ojos bien cerrados y sacando la lengua|sabor ojo fuera sacar horrible broma asco
🤑|cara con lengua de dinero|boca pensando
🤗|cara con manos abrazando|sonrisa abrazo
🤭|cara con mano sobre la boca|vaya uy ostras chanfle
🤫|cara pidiendo silencio|callado
🤔|cara pensante|pensando duda pensativa pensar
🤐|cara con la boca cerrada con cierre|cremallera
🤨|cara con ceja alzada|escéptico desconfiado
😐|cara neutral|inexpresivo neutro indiferente
😑|cara sin expresión|inexpresivo inexpresiva inexpresión nada
😶|cara sin boca|silencio callado
😏|cara sonriendo con superioridad|listillo sonrisa sarcástico gesto creído
😒|cara de desaprobación|rechazo insatisfacción enojado aburrido
🙄|cara revoleando los ojos|vueltos frustración blanco
😬|cara haciendo una mueca
🤥|cara de mentiroso|pinocho nariz mentira
😌|cara de alivio|aliviado
😔|cara desanimada|pensativo desanimado alicaído triste deprimido pensativa pena
😪|cara de sueño|dormir gota
🤤|cara babeando|baba
😴|cara durmiendo|zzz sueño dormido dormir
😷|cara con barbijo|máscara malo enfermo mascarilla médica resfrío
🤒|cara con termómetro|malo enfermo
🤕|cabeza vendada|venda herida dolor cara vendas herido
🤢|cara de náuseas|vomitar vómito
🤮|cara vomitando|vomitar malo enfermo
🤧|cara de estornudo|pañuelo estornudar estornudando resfrío
🥵|cara con calor|sudor golpe fiebre roja
🥶|cara con frío|helado congelado congelada
🥴|cara de grogui|mareado intoxicado entonado atontado
😵|cara de mareado|mareo mareada
🤯|cabeza explotando|explosión
🤠|cara con sombrero de vaquero|vaquera
🥳|cara de fiesta|matasuegras gorro celebración capirote cumpleaños felicidades
🥸|cara disfrazada|nariz incógnito gafas disimulo disfraz careta
😎|cara sonriendo con lentes de sol|guay gafas onda
🤓|cara de nerd|friqui friki empollón geek anteojos
🧐|cara con monóculo|estirado aristocrático
😕|cara de confusión|confuso triste confundido
😟|cara de preocupación|preocupado preocupada
🙁|cara con el ceño ligeramente fruncido|triste
☹️|cara con el ceño fruncido|triste
😮|cara con la boca abierta|sorpresa empatía
😯|cara estupefacta|sorprendido estupefacto alucinado sorpresa
😲|cara asombrada|pasmado asombrado alucinado sorprendido horrorizado asombro
😳|cara sonrojada|sonrojado colorado
🥺|cara suplicante|favor piedad ojos adorables implorar
😦|cara boquiabierta|ceño fruncido boca abierta
😧|cara de angustia|angustiada angustiado sufrir
😨|cara de miedo|miedoso asustada asustado terror temor horror
😰|cara con ansiedad y sudor|frío
😥|cara triste pero aliviada|menos mal decepcionado aliviado sudor decepción alivio
😢|cara con llanto|triste llorar lágrima llorando tristeza pena
😭|cara llorando fuerte|triste llorar lágrima lágrimas
😱|cara de terror|pánico miedo gritando asustado horror grito
😖|cara de frustración|frustrado tristeza enojo
😣|cara perseverante|frustración desesperación desesperada perseverar perdón me equivoqué equivocado
😞|cara de decepción|decepcionado decepcionada
😓|cara con sudor frío
😩|cara de cansancio|agotada cansado agotado exhausto
😫|cara cansada|cansado exhausto agotado
🥱|cara de bostezo|sueño dormido cansado aburrido
😤|mirada de triunfo|enfado cara resoplando cabreo victoria gané
😡|cara de odio|furia enfadado cabreada cabreo rojo ira enojo enojado
😠|cara de enojado|histérico enfadado enfadada enojo
🤬|cara con símbolos en la boca|símbolo palabrota maldecir
😈|sonriente con cuernos|sonrisa demonio cara sonriendo pícaro diablo
👿|granuja|diablo demonio cuernos cara enfadada fantasía
💀|cráneo|muerte monstruo cuento cara calavera miedo
☠️|calavera|muerte huesos cara cruzados
💩|caca|mojón mierda cómic ojos gracioso estiércol cara
🤡|cara de payaso
👹|cara de ogro japonés|sonrisa demonio oni cuernos cuento fantasía
👺|cara de demonio japonés|tengu monstruo fantasía cuento
👻|fantasma|monstruo cuento criatura cara fantasía
👽|alienígena|ovni extraterrestre criatura cara alien
👾|monstruo extraterrestre|ovni alienígena criatura cara alien
🤖|robot|monstruo cara
😺|gato sonriendo|sonrisa feliz alegre cara
😸|gato sonriendo con ojos sonrientes|sonrisa sonriente cara llorando risa
😹|gato llorando de risa|lágrima cara lágrimas alegría
😻|gato sonriendo con ojos de corazón|enamorado cara sonriente corazones amor
😼|gato sarcástico|sonrisa irónico haciendo mueca cara
😽|gato mandando un beso|besando cariñoso cara ojos cerrados
🙀|gato asustado|sorpresa preocupación pánico cara
😿|gato llorando|triste pena lágrima cara
😾|cara de gato enfadado
🙈|mono con ojos tapados|prohibido mal cara ver no
🙉|mono con orejas tapadas|prohibido oídos tapados mal cara oír no
🙊|mono con boca tapada|prohibido mal cara silencio secreto no hablar callado
💌|carta de amor|correo corazón sobre romance
💘|corazón con flecha|emoción amor
💝|corazón con moño|san valentín lazo emoción amor
💖|corazón brillante|emoción amor
💗|corazón que crece|nervioso latido emocionado creciente entusiasmado emoción amor
💓|corazón que palpita|latido emoción latiendo amor palpitar latidos
💞|corazones que giran|giratorio giratorios corazón vueltas girar emoción amor
💕|dos corazones|corazón amor amantes enamorado
💟|corazón de decoración|adorno
❣️|exclamación con forma de corazón|puntuación
💔|corazón roto|partido emoción
❤️‍🔥|corazón en llamas|pasión lujuria fuego amor
❤️‍🩹|corazón vendado|salud recuperación mejorar mejor curarse bien
❤️|corazón rojo|te amo emoción amor
🧡|corazón naranja|emoción
💛|corazón amarillo|emoción
💚|corazón verde|emoción
💙|corazón azul|emoción
💜|corazón morado|emoción
🤎|corazón marrón|emoción
🖤|corazón negro
🤍|corazón blanco|emoción
💋|marca de beso|romance labios
💯|cien puntos|pleno 100
💢|enojo|símbolo enfado enfadado cómic señal emoción cómics
💥|colisión|cómic explosión emoción choque
💫|mareado|símbolo mareo estrella emoción cómic ver estrellas
💦|gotas de sudor|emoción cómic sudar cómics
💨|salir corriendo|humo correr cómic carrera
🕳️|agujero|orificio
💬|globo de diálogo|conversación cómic bocadillo hablar burbuja
🗨️|globo de diálogo izquierdo|conversación burbuja bocadillo izquierda cómic
🗯️|globo de enojo derecho|rabia enfado cabreo bocadillo derecha enojado cómic burbuja
💭|globo de pensamiento|cómic burbuja bocadillo pensar
💤|símbolo de sueño|zzz dormir cómic roncar estar durmiendo emoción dormido cómics
👋|mano saludando|saludo saludar agitar hola chau adiós
🤚|palma de la mano|levantado dorso
🖐️|mano abierta|dedo yo palma dedos
✋|mano levantada|choca esos cinco papel palma abierta
🖖|saludo vulcano|spock mano trek star dedos
👌|señal de OK|aprobación mano gesto
🤌|dedos juntos apuntando hacia arriba|sarcasmo mano italiano italia gesto
🤏|mano pellizcando|poquito poco pellizco
✌️|gesto de victoria|señal mano tijera dedos
🤞|dedos cruzados|suerte mano cruzar
🤟|gesto de te quiero|mano
🤘|gesto de cuernos|rock mano haciendo signo dedo roll dedos
🤙|gesto de llamada|pulgar meñique mano haciendo llamar
👈|dorso de mano con índice a la izquierda|dedo
👉|dorso de mano con índice a la derecha|dedo
👆|dorso de mano con dedo índice hacia arriba|apuntar
🖕|dorso de mano con dedo medio hacia arriba|peineta corazón insulto
👇|dorso de mano con dedo índice hacia abajo|apuntar aquí
☝️|dedo índice hacia arriba|mano apuntar
👍|pulgar hacia arriba|señal mano ok bien dale listo acuerdo
👎|pulgar hacia abajo|señal mano
✊|puño levantado|alto puñetazo mano cerrado piedra cerrada
👊|puño cerrado|puñetazo
🤛|puño a la izquierda|hacia
🤜|puño a la derecha|hacia
👏|manos aplaudiendo|señal palmas aplaudir aplauso aplausos felicidades bravo
🙌|chocar las manos|levantadas celebrando mano hurra gesto celebración festejo cinco celebrar bravo
👐|manos abiertas|gesto
🤲|palmas hacia arriba juntas|oración
🤝|apretón de manos|acuerdo reunión trato
🙏|manos en oración|rezar favor orar mano gracias
✍️|mano escribiendo|lápiz escribir
💅|pintarse las uñas|manicura esmalte cosmética
🤳|selfie|teléfono selfi cámara autofoto
💪|bíceps flexionado|músculo fuerte cómic fuerza ánimo
🦾|brazo mecánico|prótesis ortopedia accesibilidad
🦿|pierna mecánica|prótesis ortopedia accesibilidad
🦵|pierna|patada extremidad
🦶|pie|pisotón patada
👂|oreja|cuerpo
🦻|oreja con audífono|sordo prótesis auditiva accesibilidad
👃|nariz|cuerpo
🧠|cerebro|inteligente
🫀|corazón humano|pulso órgano latido cardiología anatomía
🫁|pulmones|respirar respiración órgano inhalar exhalar
🦷|diente|muela molar dentista
🦴|hueso|esqueleto
👀|ojos|cara
👁️|ojo|cuerpo
👅|lengua|cuerpo
👄|boca|labios
👶|bebé|niño joven persona cara
🧒|infante|neutro joven género crío
👦|niño|joven persona nene chico cara
👧|niña|joven chica
🧑|persona adulta|neutro género
👱|persona adulta rubia|rubios rubio rubias cara
👨|hombre|adulto señor persona cara
🧔|persona con barba|barbudo barbas
👩|mujer|adulta señora persona cara
🧓|adulto mayor|persona maduro género no especificado neutro adulta madura
👴|hombre mayor|anciano viejo señor cara
👵|mujer mayor|anciana vieja señora cara
🙍|persona frunciendo el ceño|gesto fruncido
🙎|persona haciendo pucheros|gesto
🙅|gesto de está mal|prohibido persona haciendo no mano cruzados brazos
🙆|gesto de está bien|vale persona haciendo acuerdo ok mano
🙆‍♂️|hombre haciendo el gesto de "de acuerdo"|vale ok mano
🙆‍♀️|mujer haciendo el gesto de "de acuerdo"|vale ok mano
💁|persona de mostrador de información|mano
💁‍♂️|empleado de mostrador de información|mano hombre
💁‍♀️|empleada de mostrador de información|mujer mano
🙋|persona levantando la mano|levantada levantar gesto feliz yo contenta
🙋‍♂️|hombre con la mano levantada|levantar gesto
🙋‍♀️|mujer con la mano levantada|levantar gesto
🧏|persona sorda|sordera oír oído escuchar accesibilidad
🙇|persona haciendo una reverencia|perdón gesto disculpa
🙇‍♂️|hombre haciendo una reverencia|perdón gesto disculpa
🙇‍♀️|mujer haciendo una reverencia|perdón gesto disculpa
🤦|persona con la mano en la frente|incredulidad facepalm
🤦‍♂️|hombre con la mano en la frente|incredulidad facepalm
🤦‍♀️|mujer con la mano en la frente|incredulidad facepalm
🤷|persona encogida de hombros|indiferencia encogerse duda
🤷‍♂️|hombre encogido de hombros|indiferencia encogerse duda
🤷‍♀️|mujer encogida de hombros|indiferencia encogerse duda
👨‍🎓|estudiante hombre|universitario licenciado graduado
👩‍🎓|estudiante mujer|universitaria licenciada graduada
👨‍🏫|docente hombre|profesor maestro instructor educador
👩‍🏫|docente mujer|profesora maestra instructora educadora
👨‍💼|oficinista hombre|oficina empresa ejecutivo director
👩‍💼|oficinista mujer|oficina empresa ejecutiva directora
👨‍💻|profesional de la tecnología hombre|tecnólogo programador informático desarrollador
👩‍💻|profesional de la tecnología mujer|tecnóloga programadora informática desarrolladora
👮|agente de policía|personas persona oficial cara
🕵️|detective|espía cara persona investigación búsqueda agente
💂|guardia|real británica sombrero inglés hombre cara
🥷|ninja|sigilo oculto luchador guerrero furtivo
👷|profesional de la construcción|trabajador obrero casco
🤴|príncipe|corona
👸|princesa|hadas fantasía cuento
👳|persona con turbante|hombre cara
👲|persona con gorro chino|mao gua pi
🧕|mujer con hiyab|pañuelo
🤵|persona con esmoquin|novio
👰|persona con velo|novia boda
🤰|mujer embarazada|embarazo
🤱|lactancia materna|pecho dar bebé amamantar
👼|cara de ángel bebé|cuento
🎅|Santa Claus|papá noel navidad celebración fiesta
🤶|Mamá Noel|navidad abuela
🦸|personaje de superhéroe|superpoder superheroína heroína héroe bien
🦹|personaje de supervillano|villano villana supervillana superpoder mal
🧙|persona maga|hechicero hechicera brujo bruja
🧚|hada|titania puck oberón campanilla
🧛|vampiro|no muerto viviente drácula
🧜|persona sirena|tritón sireno
🧝|elfo|mágico
🧞|genio|lámpara
🧟|zombi|no muerto viviente
💆|masaje facial|salón persona recibiendo cara spa relax belleza
💇|corte de pelo|persona cortándose peluquero belleza
🚶|persona caminando|caminar andar caminata
🧍|persona de pie|levantarse levantado levantada
🧎|persona de rodillas|arrodillarse arrodillado arrodillada
🏃|persona corriendo|maratón deporte carrera deportista correr
🏃‍♂️|hombre corriendo|maratón correr carrera
🏃‍♀️|mujer corriendo|maratón correr carrera
💃|mujer bailando|bailar persona flamenco baile bailarina bailarín
🕺|hombre bailando|bailar baile
🕴️|hombre de traje|persona trajeada levitando negocios levitar
👯|mujeres de fiesta|personas orejas conejo bailar persona mujer conejita chicas
🧖|persona en una sauna|vapor
🧗|persona escalando|escalador alpinista
🤺|persona haciendo esgrima|espada esgrimista
🏇|carrera de caballos|jinete carreras caballo deporte
⛷️|persona esquiando|nieve esquiador esquí deporte
🏂|snowboard|practicante nieve tabla deporte
🏌️|jugador de golf|persona jugando pelota golfista
🏄|surf|surfear persona haciendo surfista deporte
🚣|bote a remo|persona remando barca vehículo remos
🏊|persona nadando|natación nadar
⛹️|persona con una pelota|botando balón botar deporte básquet
🏋️|persona levantando pesas|peso levantador halterofilia deporte
🚴|persona en bicicleta|ciclista ciclismo
🚵|persona en bicicleta de montaña|mountain bike ciclista
🤸|persona haciendo voltereta lateral|rueda pirueta gimnasia acrobacia voletereta deporte
🤼|personas luchando|luchador lucha persona pelea luchar luchadores deporte
🤽|persona jugando al waterpolo|waterpolista deporte agua
🤾|handball|persona jugando balonmano balonmanista pelota mano
🤹|persona haciendo malabares|malabarista malabarismo equilibrio
🧘|persona en posición de loto|yoga meditación
🧘‍♂️|hombre en posición de loto|yoga meditación
🧘‍♀️|mujer en posición de loto|yoga meditación
🛀|persona en la bañera|baño
🛌|persona durmiendo|cama hotel dormir
👭|mujeres de la mano|pareja novias lesbianas
👫|mujer y hombre de la mano|pareja novios
👬|dos hombres de la mano|pareja novios gays
💏|pareja besándose|romance personas beso romántico
💑|pareja enamorada|personas enamoradas amor
👨‍👩‍👦|familia: hombre, mujer, niño
👨‍👩‍👧|familia: hombre, mujer, niña
👨‍👩‍👧‍👦|familia: hombre, mujer, niña, niño
👩‍👦|familia: mujer y niño
👩‍👧|familia: mujer y niña
🗣️|silueta hablando|hablar cara cabeza parlante
👤|silueta de busto
👥|dos siluetas de bustos
🫂|personas abrazándose|saludo gracias despedida adiós abrazo
👪|familia
👣|huellas|pies pisada pie cuerpo
`),
  grupo('Animales y naturaleza', `
🐵|cara de mono
🐒|mono|simio macaco
🦍|gorila|simio primate animal
🦧|orangután|simio primate mono
🐶|cara de perro|mascota
🐕|perro|perrito perrete cachorro
🦮|perro guía|lazarillo invidente ciego accesibilidad
🐩|caniche|perro perrito animal
🐺|lobo|cara animal
🦊|zorro|cara animal
🦝|mapache|ojeras maquillaje ladino curioso astuto
🐱|cara de gato|mascota
🐈|gato|minino gatete gatito
🦁|león|zodiaco leo cara animal
🐯|cara de tigre
🐅|tigre|felino
🐆|leopardo|felino
🐴|cara de caballo
🐎|caballo|ecuestre carreras caballos
🦄|unicornio|cara animal
🦓|cebra|raya
🦌|ciervo|cervatillo bambi
🦬|bisonte|cíbolo búfalo
🐮|cara de vaca
🐂|buey|zodiaco tauro cabestro
🐃|búfalo de agua
🐄|vaca|res bovino
🐷|cara de cerdo|gorrino chancho animal
🐖|cerdo|puerco gorrino cochino chancho animal
🐗|jabalí|cerdo salvaje
🐽|hocico de cerdo|nariz morro cara chancho animal
🐏|carnero|zodiaco morueco aries
🐑|oveja|ovino cordero borrego
🐐|cabra|zodiaco chivo caprino capricornio
🐪|dromedario|joroba desierto camello
🐫|camello|jorobas dromedario desierto bactriano
🦙|llama|vicuña lana guanaco alpaca
🦒|jirafa|manchas
🐘|elefante|paquidermo
🦣|mamut|lanudo extinguido colmillo
🦏|rinoceronte|paquidermo
🦛|hipopótamo|paquidermo
🐭|cara de ratón
🐁|ratón|roedor
🐀|rata|roedor
🐹|hámster|mascota cara
🐰|cara de conejo|mascota
🐇|conejo|gazapo conejito
🐿️|ardilla
🦫|castor|roedor
🦔|erizo|púas espinas
🦇|murciélago|vampiro
🐻|oso|cara
🐨|koala|marsupial cara
🐼|panda|oso cara animal
🦥|perezoso|vago lento gandul
🦦|nutria|pesca juguetón bromista
🦨|mofeta|tufo peste mal olor hedor apestar zorrino
🦘|canguro|salto saltar marsupial
🦡|tejón|melero miel ratel
🐾|huellas de pezuñas|pezuña pata huella animal
🦃|pavo|ave
🐔|gallina|pollo gallinácea ave
🐓|gallo|pollo gallinácea gallina ave
🐣|pollito rompiendo el cascarón|pollo huevo ave nacer animal
🐤|cara de pollito|polluelo pollo ave animal
🐥|pollito de frente|pollo ave
🐦|pájaro|pajarillo ave
🐧|pingüino|ave
🕊️|paloma|paz pájaro ave
🦅|águila|ave animal
🦆|pato|ave animal
🦢|cisne|patito feo ave
🦉|búho|pájaro lechuza ave animal
🦤|dodo|pájaro mauricio extinguido dronte ave
🪶|pluma|plumaje pájaro ligero ave
🦩|flamenco|tropical ostentoso extravangante
🦚|pavo real|plumas orgulloso ave
🦜|loro|pirata papagayo hablar ave
🐸|rana|cara animal
🐊|cocodrilo|caimán
🐢|tortuga|galápago
🦎|lagartija|reptil lagarto animal
🐍|serpiente|víbora reptil culebra
🐲|cara de dragón|fantasía cuento
🐉|dragón|fantasía cuento
🦕|saurópodo|diplodocus brontosaurio braquiosaurio
🦖|t-rex|tiranosaurio
🐳|ballena soplando un chorro de agua|soltando animal
🐋|ballena|cetáceo cachalote
🐬|delfín|cetáceo
🦭|foca|león marino lobo
🐟|pez|zodiaco piscis pescado pececillo
🐠|pez tropical|animal
🐡|pez globo
🦈|tiburón|pez animal
🐙|pulpo|octópodo cefalópodo
🐚|caracola marina|espiral concha marino caracol animal
🐌|caracol|molusco caracola
🦋|mariposa|insecto bonito bonita
🐛|oruga|insecto gusano bicho animal
🐜|hormiga|insecto antenas
🐝|abeja|miel insecto
🪲|escarabajo|insecto bicho
🐞|mariquita|insecto cochinilla escarabajo animal
🦗|grillo|saltamontes
🪳|cucaracha|plaga insecto bicho alimaña
🕷️|araña|insecto
🕸️|telaraña|tela araña
🦂|escorpión|zodiaco escorpio
🦟|mosquito|virus malaria insecto fiebre
🪰|mosca|podrido mal olor bicho basura
🪱|gusano|parásito oruga lombriz
🦠|microbio|virus germen bacteria ameba
💐|ramo de flores|bouquet
🌸|flor de cerezo
💮|flor blanca|sello
🏵️|roseta|planta flor
🌹|rosa|flor
🥀|flor marchita|marchitarse marchitada tristeza
🌺|flor de hibisco
🌻|girasol|sol flor
🌼|flor
🌷|tulipán|flor
🌱|plántula|plantón planta joven plantita hojas renacer brote
🪴|planta de maceta|tiesto crecer
🌲|árbol de hoja perenne|siempreverde pino
🌳|árbol caducifolio|hoja caduca hojas caducas
🌴|palmera|árbol palma
🌵|cactus|planta
🌾|espiga de arroz|planta
🌿|hierba|verde hoja
☘️|trébol|planta
🍀|trébol de cuatro hojas|suerte
🍁|hoja de arce
🍂|hojas caídas|caída
🍃|hoja al viento|soplar revolotear hojas revoloteando
🍄|champiñón|seta hongo
`),
  grupo('Comida y bebida', `
🍇|uvas|uva racimo fruta agracejo
🍈|melón|fruta
🍉|sandía|fruta
🍊|mandarina|naranja fruta
🍋|limón|fruta citrón cítrico
🍌|banana|plátano fruta planta
🍍|piña|fruta ananás planta ananá
🥭|mango|tropical fruta
🍎|manzana roja|poma fruta
🍏|manzana verde|poma fruta
🍐|pera|perilla fruta
🍑|melocotón|fruta durazno
🍒|cerezas|guindas fruta cereza planta
🍓|fresa|fruta fresón planta frutilla
🫐|arándanos|mirtilo frutos bosque baya azul arándano
🥝|kiwi|fruta comida
🍅|tomate|verdura fruta ensalada
🫒|aceituna|oliva comida aperitivo
🥥|coco|piña colada palmera
🥑|aguacate|fruta comida palta
🍆|berenjena|verdura fruto vegetal planta
🥔|papa|verdura patata comida vegetal
🥕|zanahoria|verdura comida vegetal
🌽|mazorca de maíz|mijo espiga planta choclo
🌶️|pimiento picante|planta chile comida
🫑|pimiento|verdura rojo morrón chile ají
🥒|pepino|verdura pepinillo comida vegetal
🥬|verdura de hoja verde|pak choi lechuga kale col bok choy
🥦|brócoli|repollo col
🧄|ajo|vampiro condimento
🧅|cebolla|llorar condimento
🥜|maní|verdura fruto seco comida cacahuetes cacahuete vegetal
🌰|castaña|fruto seco castaño indias
🍞|pan|tostada rebanada molde rodaja comida
🥐|croissant|francés cruasán comida bollo medialuna
🥖|baguette|pan francés comida barra baguete
🫓|pan sin levadura|tortilla pita naan arepa
🥨|bretzel|pretzel galleta salada
🥯|bagel|panadería pan bocadillo
🥞|hotcakes|tortitas tortita postre pancakes dulce comida panqueques
🧇|gofre|waffle
🧀|cuña de queso|trozo
🍖|carne con hueso|restaurante comida
🍗|pata de pollo|restaurante muslo comida
🥩|corte de carne|filete chuleta
🥓|tocino|panceta comida carne beicon bacon
🍔|hamburguesa|burger
🍟|papas fritas|restaurante patatas hamburguesa comida
🍕|pizza|restaurante porción comida
🌭|salchicha|perrito caliente pancho pan comida
🥪|sándwich|emparedado bocata bocadillo
🌮|taco|mexicano comida mexicana
🌯|burrito|wrap tex mex mexicano comida mexicana
🫔|tamal|wrap mexicano mejicano mexicana comida
🥙|fajita|pan relleno pita kebab falafel durum comida gyro
🧆|falafel|garbanzo albóndiga
🥚|huevo|comida
🍳|sartén|huevo freír cocinar restaurante cocina
🥘|paella|comida arroz sartén
🍲|olla de comida|restaurante puchero
🫕|fondue|suizo queso olla chocolate
🥣|cuenco con cuchara|desayuno cereal
🥗|ensalada|verde comida bol
🍿|palomitas de maíz|pochoclo cine canchita
🧈|mantequilla|lácteo
🧂|sal|salero condimento
🥫|comida enlatada|lata conserva
🍱|caja de bento|restaurante comida japonesa
🍘|galleta de arroz
🍙|bola de arroz|restaurante onigiri japonés japonesa comida
🍚|arroz cocido|restaurante japonesa comida china
🍛|arroz con curry|restaurante comida
🍜|tazón de fideos|ramen chinos calientes comida china bol
🍝|espagueti|restaurante pasta pastas espaguetis comida
🍠|batata asada|restaurante patata papa comida
🍢|brocheta de mariscos|pincho oden marisco japonés restaurante japonesa comida brochettes brochetas
🍣|sushi|restaurante japonesa comida
🍤|camarones fritos|restaurante gamba frita frito tempura japonesa comida
🍥|pastel de pescado|japonés comida japonesa restaurante croqueta
🥮|pastel de luna|yuebing otoño festival
🍡|brocheta dulce japonesa|restaurante postre pincho japonés dango comida
🥟|dumpling|masa jiaozi gyōza comida
🥠|galleta de la fortuna|superstición profecía adivinación
🥡|caja para llevar|restaurante recipiente
🦀|cangrejo|zodiaco cáncer animal
🦞|bogavante|pinzas marisco langosta
🦐|camarón|marisco langostino gamba comida
🦑|calamar|molusco comida
🦪|ostra|perla buceo
🍦|helado en cucurucho|restaurante dulce frío comida
🍧|hielo molido|raspado postre helado granizado hawaiano restaurante frío dulce comida
🍨|helado|sorbete postre helada dulce crema
🍩|dona|rosquilla pastel dónut berlina postre dulce comida
🍪|galleta|postre pasta dulce comida café
🎂|torta de cumpleaños|tarta celebración velas pastel fiesta
🍰|porción de torta|trozo tarta restaurante pedazo rebanada pastel fiesta dulce cumpleaños celebración
🧁|magdalena|repostería dulce cupcake
🥧|pastel|relleno masa
🍫|tableta de chocolate|restaurante barra
🍬|caramelo|golosina dulce chuchería chuche postre
🍭|paleta dulce|piruleta golosina chuchería chuche chupetín
🍮|flan|pudding postre dulce
🍯|tarro de miel|dulce pote
🍼|biberón|leche botella bibi bibe bebé mamadera
🥛|vaso de leche|bebida
☕|bebida caliente|té café
🫖|tetera|té infusión bebida
🍵|tazón de té|taza bebida
🍶|sake|tazón restaurante botella bebida bar japonés
🍾|botella descorchada|corcho cava beber bar festejar champaña champán celebrar bebida
🍷|copa de vino|vaso bebida bar restaurante
🍸|copa de cóctel|restaurante bar
🍹|bebida tropical|restaurante bar trago cóctel
🍺|tarro de cerveza|restaurante jarra bar jarro bebida
🍻|brindis con cerveza|restaurante jarras brindando jarra bar jarro festejar celebrar bebida
🥂|copas brindando|copa celebración brindis brindar bebida
🥃|vaso de whisky|licor copa chupito pequeño
🥤|vaso con pajita|zumo refresco
🧋|té de burbujas|perla leche burbuja bubble tea boba
🧃|tetrabrik|zumo envase cartón brick
🧉|mate|infusión bebida
🧊|cubito de hielo|iceberg frío
🥢|palillos|hashi cubiertos
🍽️|plato y cubiertos|tenedor restaurante cuchillo
🍴|cuchillo y tenedor|restaurante cubiertos
🥄|cuchara|cucharilla cubiertos cucharita
🔪|cuchillo de cocina|cocinar arma
🏺|vasija|zodiaco jarra beber ánfora acuario
`),
  grupo('Actividades', `
🎃|calabaza|linterna halloween celebración
🎄|árbol de Navidad|celebración abeto
🎆|fuegos artificiales|celebración fiesta festejo
🎇|bengala|fuegos artificiales celebración fiesta festejo
🧨|petardo|fuegos artificiales explosivo dinamita
✨|chispas|estrellas bengala estrella brillo
🎈|globo|celebración fiesta
🎉|lanzador de serpentina|fiesta confeti celebración cañón felicidades celebrar
🎊|confeti|celebración bola piñata festejo
🎋|árbol de tanabata|festividad celebración papel japonesa fiesta estrellas
🎍|adorno para pinos|kadomatsu decoración pino celebración bambú año nuevo japonés
🎎|muñecas japonesas|hinamatsuri festival celebración muñeca japón festividad
🎏|banderín con forma de carpa|koinobori celebración carpas japonés festejo bandera
🎐|campanilla de viento|furin
🎑|ceremonia japonesa|tsukimi luna contemplación celebración otsukimi
🧧|sobre rojo|regalo lai see hóngbāo buena suerte
🎀|moño|lazo celebración regalo festejo cinta
🎁|regalo|envuelto presente envoltorio celebración moño
🎗️|cinta conmemorativa|lazo conmemorativo conmemoración
🎟️|entradas|evento entrada admisión acceso
🎫|boleto|tique admisión acceso entretenimiento entrada
🎖️|medalla militar|celebración
🏆|trofeo|premio copa
🏅|medalla deportiva|premio triunfo deportes
🥇|medalla de primer lugar|primero oro
🥈|medalla de segundo lugar|plata
🥉|medalla de tercer lugar|tercero bronce
⚽|pelota de fútbol|balón
⚾|pelota de béisbol|baseball balón
🥎|pelota de softball|bola
🏀|pelota de básquet|deporte canasta balón baloncesto cesto básquetbol
🏐|vóleibol|pelota juego balón deporte
🏈|pelota de fútbol americano|deporte balón
🏉|pelota de rugby|deporte balón
🎾|pelota de tenis|deporte raqueta
🥏|disco volador|frisbee
🎳|bolos|juego bola bowling boliche
🏏|cricket|pelota juego críquet deporte
🏑|hockey sobre hierba|pelota palo juego deporte césped
🏒|hockey sobre hielo|palo disco deporte
🥍|lacrosse|raqueta pelota palo bola
🏓|tenis de mesa|ping pong pelota juego paleta deporte
🏸|bádminton|volante raqueta pluma deporte
🥊|guante de boxeo|deporte
🥋|uniforme de artes marciales|taekwondo kárate judo deporte
🥅|portería|red deporte arco
⛳|banderín en hoyo|golf
⛸️|patinaje sobre hielo|patín deporte
🎣|caña de pescar|pez pesca esparcimiento entretenimiento tiempo pescado libre
🤿|máscara de buceo|tubo esnórquel buzo bucear
🎽|camiseta para correr|deporte sin mangas banda musculosa
🎿|esquís|nieve esquíes esquí esquiar deporte
🛷|trineo
🥌|piedra de curling|roca juego
🎯|dardo en el centro|juego blanco diana objetivo
🪀|yoyó|juguete fluctuar efecto dieta
🪁|cometa|volar viento planear juguete
🔫|pistola de agua|verano juguete
🎱|bola ocho|juego negra billar pool
🔮|bola de cristal|buena fortuna adivinación futuro fantasía adivinar
🪄|varita mágica|prestidigitación mago magia hechicero bruja
🎮|video juegos|videojuego mando videoconsola juego joystick control
🕹️|joystick|videojuego palanca mando juego video control
🎰|tragamonedas|máquina tragaperras juego casino apuestas apostar
🎲|dado|juego
🧩|pieza de rompecabezas|puzle pista conectar
🧸|osito de peluche|oso juguete
🪅|piñata|fiesta celebración caballito
🪆|muñeca rusa|rusia matrioska mamushka babushka matrioshka
♠️|picas|palo juego carta palos naipes juegos cartas
♥️|corazones|palo juego carta palos naipes juegos cartas
♦️|diamantes|palo juego carta palos naipes juegos cartas
♣️|tréboles|palo juego carta palos naipes juegos cartas
♟️|peón de ajedrez
🃏|carta comodín|joker naipes
🀄|dragón rojo de mahjong|juego mosaico
🎴|carta|naipe japonés hanafuda flor cartas flores juego
🎭|máscaras de teatro|entretenimiento artes escénicas arte actuación
🖼️|cuadro enmarcado|museo marco pintura arte
🎨|paleta de pinturas|pintura pintor artista arte
🧵|hilo|costura coser carrete aguja
🪡|aguja de coser|tejer punto hilar bordado
🧶|ovillo|tejer punto croché bola
🪢|nudo|trenzar enredar atar anudar
`),
  grupo('Viajes y lugares', `
🌍|globo terráqueo Europa/África|tierra planeta mundo mostrando mapa
🌎|globo terráqueo América|tierra planeta mundo mostrando mapa
🌏|globo terráqueo Asia/Oceanía|tierra planeta mundo mostrando australia mapa
🌐|globo terráqueo con meridianos|tierra mundo paralelos
🗺️|mapamundi|mundo mapa mundial
🗾|mapa de Japón
🧭|brújula|orientación navegación magnético compás
🏔️|montañas nevadas|nieve montaña frío
⛰️|montañas|monte montaña
🌋|volcán|erupción volcánica fuego
🗻|monte Fuji|montaña
🏕️|campamento|vacaciones camping acampada carpa acampar
🏖️|playa y sombrilla|vacaciones mar
🏜️|desierto|arena
🏝️|isla desierta
🏞️|parque nacional|vacaciones atracción
🏟️|estadio
🏛️|edificio clásico|monumento
🏗️|edificio en construcción|obra
🧱|ladrillo|pared muro cemento arcilla
🪨|piedra|roca peñasco peña pedrusco
🪵|madera|tronco palos madero leña hoguera
🛖|cabaña|yurta casa
🏘️|viviendas|urbanización edificio casas
🏚️|edificio abandonado|vacía inhabitada deshabitada casa abandonada
🏠|casa|vivienda hogar
🏡|casa con jardín|vivienda construcción hogar
🏢|edificio de oficinas|construcción
🏣|oficina de correo japonesa|correos japón edificio
🏤|oficina de correo europea|correos europa edificio
🏥|hospital|médico medicina edificio doctor
🏦|banco|edificio banca
🏨|hotel|turismo edificio alojamiento
🏩|motel|hotel amor edificio alojamiento
🏪|tienda 24 horas|comestibles establecimiento edificio
🏫|escuela|edificio colegio
🏬|centro comercial|grandes almacenes comercio tienda shopping edificio
🏭|fábrica|industria edificio
🏯|castillo japonés|construcción edificio
🏰|castillo europeo|construcción europa edificio
💒|casamiento en capilla|romance iglesia celebrando boda
🗼|Torre de Tokio
🗽|Estatua de la Libertad|nueva york estados unidos
⛪|iglesia|religión edificio cruz cristianismo
🕌|mezquita|religión islam musulmán edificio
🛕|templo hindú
🕍|sinagoga|religión judaísmo templo edificio
⛩️|santuario sintoísta|sintoísmo religión japón jinja edificio
🕋|Kaaba|religión islam musulmán edificio
⛲|fuente
⛺|carpa|vacaciones tienda campaña camping campamento acampar
🌁|niebla|bruma neblina
🌃|noche estrellada|estrellas
🏙️|paisaje urbano|edificio ciudad edificios
🌄|amanecer en las montañas|sol salida montaña sobre atardecer
🌅|amanecer|salida sol puesta atardecer
🌆|ciudad al atardecer|paisaje edificios
🌇|puesta de sol sobre edificios|atardecer amanecer
🌉|puente de noche
♨️|aguas termales|vapor termas fuentes caliente
🎠|caballo de carrusel|tiovivo entretenimiento calesita
🎡|noria|feria entretenimiento atracciones vuelta parque mundo diversiones
🎢|montaña rusa|parque feria entretenimiento atracciones diversiones
💈|barbería|poste barbero peluquero peluquería
🎪|circo|entretenimiento carpa
🚂|tren a vapor|vehículo locomotora viaje viajar transporte ferrocarril
🚃|tren eléctrico|vehículo vagón tranvía ferrocarril
🚄|tren de alta velocidad|rápido ferrocarril ave
🚅|tren bala|velocidad vehículo shinkansen viaje viajar transporte rápido ferrocarril
🚆|tren|vehículo ferrocarril viaje viajar transporte
🚇|subterráneo|transporte suburbano metro subte
🚈|tren ligero|transporte ferrocarril
🚉|estación de tren|tranvía transporte ferrocarril
🚊|tranvía|trolebús transporte
🚝|monorriel|tren transporte monorraíl monocarril ferrocarril
🚞|ferrocarril de montaña|vehículo viaje viajar tren transporte
🚋|vagón de tranvía|vehículo transporte
🚌|autobús|transporte bus colectivo
🚍|autobús se aproxima|vehículo próximo micro colectivo bus llega
🚎|trolebús|tranvía transporte
🚐|minibús|transporte bus autobús van combi
🚑|ambulancia|vehículo transporte asistencia médica
🚒|camión de bomberos|vehículo fuego coche transporte carro
🚓|auto de policía|vehículo coche patrulla transporte patrullero
🚔|patrullero se aproxima|vehículo próximo policía coche patrulla transporte auto
🚕|taxi|vehículo coche
🚖|taxi se aproxima|vehículo próximo transporte
🚗|auto|vehículo coche automóvil transporte carro
🚘|auto se aproxima|vehículo próximo coche automóvil transporte carro
🚙|vehículo deportivo utilitario|vacaciones furgoneta caravana camping recreativo transporte carro automóvil auto
🛻|camioneta|ranchera pickup
🚚|camión de reparto|vehículo transporte mercancías
🚛|camión articulado|vehículo tráiler transporte acoplado
🚜|tractor|vehículo agricultura
🏎️|auto de carrera|coche carreras
🏍️|moto|vehículo motocicleta carreras
🛵|scooter|moto escúter
🦽|silla de ruedas manual|accesibilidad
🦼|silla de ruedas eléctrica|accesibilidad
🛺|mototaxi|tuk rickshaw
🚲|bicicleta|vehículo bici transporte
🛴|monopatín|patinete
🛹|skateboard|tabla monopatín patineta
🛼|patines|patín cuatro ruedas rollers quad sobre
🚏|parada de autobús|colectivo bus
🛣️|autopista|carretera
🛤️|vías|vía tren ferrocarril
🛢️|tambor de petróleo|bidón barril
⛽|estación de gasolina|surtidor combustible bomba servicio nafta dispensador
🚨|luz de patrullero|policía luces coche transporte sirena auto
🚥|semáforo horizontal|tráfico señales luz tránsito luces
🚦|semáforo vertical|tráfico señales luz tránsito luces
🛑|señal de pare|stop parada octágono
🚧|señal de construcción|obras peligro cartel
⚓|ancla|gancho barco bote
⛵|velero|yate barco vela mar bote
🛶|canoa|piragua barco barca remo bote
🚤|lancha|vehículo motora barco bote
🛳️|barco de pasajeros|vehículo
⛴️|transbordador|ferry ferri barco vehículo trasbordador bote
🛥️|barco a motor|vehículo bote
🚢|barco|vehículo crucero
✈️|avión|aeroplano volar viaje viajar vehículo aire
🛩️|avioneta|avión viaje viajar vehículo aire
🛫|avión despegando|salida aeroplano partida despegue despegar checkin
🛬|avión aterrizando|llegada aeroplano aterrizar aterrizaje arribo
🪂|paracaídas|volar paravela paracaidismo ala delta
💺|asiento de transporte|silla plaza
🚁|helicóptero|volar vehículo rotores aspas
🚟|tren colgante|vehículo suspensión ferrocarril
🚠|teleférico|vehículo montaña funicular cable tren
🚡|tranvía aéreo|vehículo teleférico tren montaña colgante
🛰️|satélite|vehículo espacio
🚀|cohete|vehículo espacio
🛸|platillo volador|volante ovni
🛎️|campanilla de hotel|timbre botones campana
🧳|equipaje|viajar maleta
⌛|reloj de arena sin tiempo|temporizador
⏳|reloj de arena con tiempo|temporizador cayendo funcionando
⌚|reloj
⏰|reloj despertador|alarma hora recordatorio
⏱️|cronómetro|reloj tiempo segundos
⏲️|temporizador|reloj tiempo segundos
🕰️|reloj de repisa|sobremesa decoración
🌑|luna nueva|oscuridad negra espacio clima
🌒|luna nueva visible|espacio cuarto creciente clima
🌓|luna en cuarto creciente|espacio clima
🌔|luna gibosa creciente|espacio clima
🌕|luna llena|plenilunio espacio clima
🌖|luna gibosa menguante|espacio clima
🌗|luna en cuarto menguante|espacio clima
🌘|luna creciente menguante|clima
🌙|media luna|espacio creciente cuarto clima
🌚|luna nueva con cara|espacio
🌛|luna de cuarto creciente con cara|espacio
🌜|luna de cuarto menguante con cara|espacio creciente
🌡️|termómetro|temperatura clima
☀️|sol|soleado rayos espacio estrella calor
🌝|luna llena con cara
🌞|sol con cara|brillante
🪐|planeta con anillos|saturno saturnino
⭐|estrella blanca|estelar
🌟|estrella brillante|resplandeciente
🌠|estrella fugaz|lluvia espacio
🌌|Vía Láctea|galaxia espacio estrellas cielo
☁️|nube|tiempo nublado
⛅|parcialmente nublado|sol detrás nube nubes tiempo soleado
⛈️|tormenta|trueno nube rayo lluvia tiempo
🌤️|soleado con nubes|sol detrás nube pequeña clima
🌥️|nublado|sol detrás nube grande clima
🌦️|soleado con lluvia|sol detrás nube clima
🌧️|lluvia|nube clima
🌨️|nieve|nube frío clima
🌩️|nubes y relámpagos|rayo nube clima
🌪️|tornado|torbellino nube viento clima
🌫️|neblina|nube niebla nieve clima
🌬️|cara de viento|soplar nube clima
🌀|ciclón|tornado tifón mareo huracán clima
🌈|arcoíris|lluvia colores clima
🌂|paraguas|cerrado lluvia accesorios lluvioso clima
☂️|paraguas abierto|lluvia clima accesorio
☔|paraguas con gotas|lluvia accesorio
⛱️|sombrilla en la arena|sol playa
⚡|alto voltaje|señal peligro electricidad tensión
❄️|copo de nieve|frío clima
☃️|muñeco de nieve nevado|invierno frío clima
⛄|muñeco de nieve|sin invierno frío clima
☄️|meteorito|espacio cometa estrella
🔥|fuego|llama candela
💧|gota|sudor cómic agua sudar frío clima
🌊|ola|mar océano
`),
  grupo('Objetos', `
👓|lentes|ropa ojo gafas accesorios vestimenta
🕶️|anteojos de sol|oscuras ojo gafas vestimenta ropa oscuros
🥽|gafas de protección|soldar ocular nadar
🥼|bata de laboratorio|médico experimento doctor científico
🦺|chaleco de seguridad|emergencia
👔|corbata|ropa accesorio vestimenta camisa
👕|camiseta|ropa vestimenta remera
👖|jeans|vaqueros ropa pantalones vestimenta vaquero
🧣|bufanda|cuello abrigo
🧤|guantes|mano
🧥|abrigo|chaquetón
🧦|calcetines|ropa pies
👗|vestido|ropa mujer vestimenta
👘|kimono|ropa japonés vestimenta vestido
🥻|sari|vestido ropa prenda
🩱|traje de baño de una pieza|bañador
🩲|ropa interior|slip calzoncillos braguitas bragas bañador
🩳|pantalones cortos|shorts ropa interior calzoncillos bermudas bañador
👙|bikini|ropa playa baño vestimenta traje piscina pileta nadar
👚|ropa de mujer|femenina camisa blusa vestimenta
👛|monedero|complementos cartera accesorios vestimenta ropa monedas dinero
👜|bolso|complementos accesorios vestimenta ropa mujer cartera mano bolsa
👝|bolso de mano|complementos cartera accesorios vestimenta sobre ropa
🛍️|bolsas de compras|compra bolsa
🎒|mochila|escolar colegio maletín estudiar escuela
🩴|chancla|sandalia chinela chancleta dedo
👞|zapato de hombre|ropa calzado vestimenta
👟|zapato deportivo|zapatilla deportiva tenis ropa correr calzado vestimenta deporte
🥾|bota de senderismo|mochilero camping
🥿|bailarina|zapato calzado
👠|zapato de taco alto|tacón mujer
👡|sandalia de mujer|ropa calzado vestimenta
🩰|zapatillas de ballet|danza balé bailar
👢|bota de mujer|ropa calzado vestimenta
👑|corona|rey reina complementos accesorios vestimenta ropa
👒|sombrero de mujer|ropa accesorio vestimenta
🎩|galera|sombrero copa ropa chistera hombre caballero
🎓|gorro de graduación|celebración birrete graduado
🧢|gorra con visera|béisbol
🪖|casco militar|soldado guerrero guerra ejército
⛑️|casco con cruz blanca|cara ayuda rescatista
📿|rosario|religión cuentas collar oración
💄|lápiz labial|pintalabios maquillaje labios cosmética barra cosméticos
💍|anillo|diamante romance compromiso
💎|piedra preciosa|joya gema diamante
🔇|altavoz silenciado|silencio mute marca cancelación
🔈|altavoz a volumen bajo
🔉|altavoz a volumen medio
🔊|altavoz a volumen alto
📢|altavoz de mano|comunicación parlante estadio altavoces
📣|megáfono|comunicación parlante altavoz
📯|corneta de correo|posta instrumento clarín
🔔|campana
🔕|campana con signo de cancelación|ruido
🎼|pentagrama|partitura música sol clave
🎵|nota musical|música corchea
🎶|notas musicales|música nota corchea
🎙️|micrófono de grabación|música estudio voz
🎚️|control deslizante|volumen fader nivel música deslizar
🎛️|perillas|ruedas control potenciómetros música diales
🎤|micrófono|micro karaoke entretenimiento música
🎧|auriculares|cascos auricular música entretenimiento
📻|radio
🎷|saxofón|saxo música instrumento musical
🪗|acordeón|concertina música instrumento musical bandoneón
🎸|guitarra|música instrumento musical
🎹|teclado musical|piano música instrumento
🎺|trompeta|música instrumento musical
🎻|violín|música instrumento musical
🪕|banjo|música instrumento cuerda banyo
🥁|tambor|música baquetas palitos
🪘|tamboril|tambor ritmo conga
📱|teléfono móvil|celular
📲|teléfono móvil con una flecha|recibir llamada hacer celular
☎️|teléfono de línea|cables
📞|teléfono|comunicación auricular tubo llamar llamada
📟|buscapersonas|localizador comunicación busca
📠|máquina de fax|comunicación
🔋|pila|batería
🔌|enchufe eléctrico|electricidad corriente
💻|laptop|personal pc ordenador portátil notebook netbook computadora
🖥️|computadora de escritorio|sobremesa ordenador
🖨️|impresora|ordenador computadora accesorio
⌨️|teclado|ordenador computadora accesorio
🖱️|mouse|ratón ordenador computadora accesorio
🖲️|rueda de desplazamiento|trackball ordenador bola computadora accesorio
💽|minidisco|minidisc md disco computadora
💾|disquete|disco floppy diskette
💿|disco óptico|cd dvd blu ray
📀|DVD|disco
🧮|ábaco|matemáticas contar cálculo
🎥|filmadora|película entretenimiento cine cámara
🎞️|cuadros de película|fotograma cine
📽️|proyector de cine|película video películas
🎬|claqueta|película entretenimiento cine
📺|televisor|tv televisión video
📷|cámara fotográfica|fotos
📸|cámara con flash
📹|videocámara|vídeo cámara
📼|cinta de video
🔍|lupa hacia la izquierda|orientada buscar instrumento aumento
🔎|lupa hacia la derecha|orientada buscar instrumento aumento
🕯️|vela|luz fuego cera
💡|lámpara|luz idea electricidad cómic bombilla lamparita
🔦|linterna|luz
🏮|farol de papel japonés|restaurante linterna japonesa izakaya lámpara roja
🪔|lámpara de aceite|diya
📔|cuaderno con tapa decorativa|decoración decorado
📕|libro cerrado
📖|libro abierto
📗|libro verde
📘|libro azul
📙|libro anaranjado|naranja
📚|libros|libro pila
📓|cuaderno|libreta negro
📒|libro de contabilidad|cuaderno
📃|documento doblado|página doblada
📜|pergamino|papel
📄|documento|página hacia arriba anverso hoja frente
📰|periódico|diario noticias
🗞️|periódico enrollado|papel noticias diario
📑|pestañas de marcador|marcadores
🔖|marcapáginas|marcador
🏷️|etiqueta
💰|bolsa de dinero|dólares pago plata soles
🪙|moneda|tesoro plata oro metal dinero
💴|billete de yen|dinero banco
💵|billete de dólar|dinero banco yape pago soles plata
💶|billete de euro|dinero banco
💷|billete de libra|dinero banco
💸|billete con alas|dinero banco dólares billetes yape yapear pago
💳|tarjeta de crédito|pago
🧾|recibo|testimonio teneduría libros prueba contabilidad boleta factura voucher
💹|mercado en alza|tabla alcista yen tendencia gráfico dinero
✉️|sobre|correo carta
📧|correo electrónico|sobre comunicación
📨|mensaje entrante|sobre correo electrónico comunicación carta recibido
📩|mensaje saliente|sobre flecha correo electrónico comunicación carta enviado
📤|bandeja de salida|enviado correo comunicación saliente enviados
📥|bandeja de entrada|recibido correo comunicación recibidos entrante
📦|paquete|caja
📫|buzón cerrado bandera levantada|contenido correo
📪|buzón cerrado bandera baja|vacío bajada correo
📬|buzón abierto bandera levantada|contenido correo
📭|buzón abierto bandera baja|vacío bajada correo
📮|buzón|correo cartas
🗳️|urna con papeleta|voto votación elecciones
✏️|lápiz|lapicero escribir escolar útil
✒️|lapicera de pluma|tinta negra escribir bolígrafo
🖋️|pluma fuente|tinta estilográfica escribir bolígrafo lapicera
🖊️|lapicera|escribir bolígrafo boli
🖌️|pincel|pintar
🖍️|crayón|lápiz cera pintar dibujar
📝|nota|cuaderno notas comunicación recordatorio memo
💼|maletín|documentos cartera
📁|carpeta de archivos|archivo
📂|carpeta de archivos abierta|archivo
🗂️|separadores para tarjetas|separador fichas fichero índice archivos
📅|calendario|fecha reunión cita evento
📆|calendario con hojas|fecha recortable evento
🗒️|bloc de notas con espiral|cuaderno escribir anotador
🗓️|calendario con espiral|fechas
📇|organizador de fichas|tarjetas ficha cartera rolodex índice
📈|tendencia ascendente|gráfico gráfica evolución tabla mejorar mejor aumentar alza
📉|tendencia descendente|gráfico gráfica evolución tabla reducir peor empeorar disminuir alza
📊|gráfico de barras
📋|portapapeles|tabla pinza papeles sujetapapeles carpeta
📌|chincheta|tachuela chinche
📍|chincheta redonda|tachuela chinche dirección ubicación
📎|clip para hojas|papel
🖇️|clips unidos|unión
📏|regla recta
📐|escuadra|triángulo regla triangular
✂️|tijeras|herramienta cortar
🗃️|organizador de tarjetas|caja archivo archivador archivos
🗄️|archivador|organizador oficina archivos
🗑️|cesto|papelera cubo basura papeles
🔒|candado cerrado|cerrar
🔓|candado abierto|abrir
🔏|candado y lapicera|privacidad pluma estilográfica cerrado
🔐|candado cerrado y llave|seguro
🔑|llave|contraseña
🗝️|llave antigua
🔨|martillo|herramienta
🪓|hacha|talar madera hachuela dividir cortar
⛏️|pico|mina herramienta minería
⚒️|martillo y pico|herramienta herramientas
🛠️|martillo y llave inglesa|herramienta
🗡️|daga|puñal cuchillo arma armas
⚔️|espadas cruzadas|arma armas
💣|bomba|emoción cómic
🪃|bumerán|rebotar boomerang
🏹|arco y flecha|zodiaco sagitario arquero
🛡️|escudo|defensa protección
🪚|sierra de carpintería|talar herramienta carpintero
🔧|llave inglesa|herramienta
🪛|destornillador|tornillo herramienta atornillador
🔩|perno con tuerca|tornillo herramienta
⚙️|engranaje|herramienta
🗜️|tornillo de banco|herramienta
⚖️|balanza|zodiaco peso libra justicia
🦯|bastón|invidente ciego ciega ceguera accesibilidad
🔗|eslabones de cadena|eslabón vínculo enlace
⛓️|cadenas|cadena
🪝|gancho|garfio atrapar anzuelo agarrar
🧰|caja de herramientas|mecánico herramienta armario
🧲|imán|magnético herradura atracción
🪜|escalera|peldaño escalón escalerilla escalar
⚗️|alambique|química herramienta destilar
🧪|tubo de ensayo|químico química laboratorio experimento ciencia
🧫|placa de petri|laboratorio cultivo biólogo biología bacterias
🧬|adn|vida genética gen evolución biólogo
🔬|microscopio|laboratorio instrumento
🔭|telescopio|instrumento astronomía
📡|antena satelital|satélite comunicación
💉|jeringa|médico medicina jeringuilla aguja inyección
🩸|gota de sangre|medicina herida donar donación
💊|píldora|pastilla médico medicina comprimido medicamento
🩹|tirita|apósito
🩺|estetoscopio|médico medicina latido fonendoscopio doctor corazón
🚪|puerta
🛗|ascensor|montacargas elevador accesibilidad
🪞|espejo|reflejo reflector espéculo
🪟|ventana|vista transparente marco cristal apertura abertura
🛏️|cama|hotel dormir
🛋️|sofá y lámpara|hotel
🪑|silla|sentarse asiento
🚽|inodoro|wc váter baño
🪠|desatascador|succión servicio retrete fontanero
🚿|ducha|baño agua
🛁|bañera|baño
🪤|trampa de ratones|ratonera ratón engañar cepo cebo
🪒|cuchilla de afeitar|navaja barbero afilado afeitado
🧴|bote de crema|protector solar hidratante champú
🧷|imperdible|punk rock pañal
🧹|escoba|fregar bruja barrer
🧺|cesta|pícnic cosecha colada
🧻|rollo de papel|higiénico absorbente
🪣|cubo|cubeta cuba barreño balde
🧼|jabón|pastilla lavarse jabonera enjabonarse bañarse
🪥|cepillo de dientes|servicio limpio higiene dental
🧽|esponja|poroso limpiar absorbente
🧯|extintor|incendio extinguir apagar
🛒|carrito de compras|supermercado compra carro tienda carriito
🚬|cigarrillo|fumar cigarro permitido
⚰️|ataúd|muerte
🪦|lápida|tumba sepulcro estela cementario
⚱️|urna funeraria|muerte funeral
🧿|ojo turco|talismán nazar mal amuleto
🗿|estatua de la isla de Pascua|moái
🪧|letrero|poste pancarta cartel aviso anuncio
`),
  grupo('Símbolos', `
🏧|cajero automático|señal banco atm
🚮|cartel cesto de basura|tirar papelera señal usar
🚰|agua potable
♿|acceso para silla de ruedas|símbolo señal
🚹|símbolo de hombre|servicio señal baño aseo hombres caballeros
🚺|símbolo de mujer|servicio señal aseo mujeres baño señoras
🚻|señal de baño|wc servicios aseos público
🚼|señal de bebé|lactancia cambiar cambiador bordo
🚾|servicios|wc lavabo aseos señal baño
🛂|inspección de pasaportes|control
🛃|aduana
🛄|reclamo de equipaje|recogida equipajes maleta señal
🛅|depósito de equipaje|servicio consigna señal locker
⚠️|advertencia|señal cuidado
🚸|cruce de niños|señal cruzando
⛔|prohibido entrar|señal dirección prohibida no pasar
🚫|señal de prohibición|prohibido pasar no entrar
🚳|no se permiten bicicletas|vehículo prohibido prohibidas bicicleta señal
🚭|prohibido fumar|señal no
🚯|prohibido tirar basura|señal no
🚱|agua no potable
🚷|prohibido el paso de peatones|señal peatón
📵|no se permiten celulares|teléfono prohibido uso móviles hacer llamadas móvil
🔞|prohibido para menores de 18|menos años no apto
☢️|radiactivo|señal radioactivo radioactividad radiactividad
☣️|peligro biológico|señal riesgo
⬆️|flecha hacia arriba|norte dirección
↗️|flecha hacia la esquina superior derecha|noreste dirección arriba
➡️|flecha hacia la derecha|este dirección
↘️|flecha hacia la esquina inferior derecha|sudeste dirección abajo
⬇️|flecha hacia abajo|sur dirección
↙️|flecha hacia la esquina inferior izquierda|suroeste dirección abajo
⬅️|flecha hacia la izquierda|oeste
↖️|flecha hacia la esquina superior izquierda|noroeste dirección arriba
↕️|flecha arriba y abajo|dirección
↔️|flecha izquierda y derecha|dirección
↩️|flecha derecha curvándose a la izquierda|dirección curva
↪️|flecha izquierda curvándose a la derecha|dirección curva
⤴️|flecha derecha curvándose hacia arriba|dirección curva
⤵️|flecha derecha curvándose hacia abajo|dirección curva
🔃|flechas verticales en sentido horario|señal recarga
🔄|flechas horizontales en sentido horario|antihorario señal recarga dirección
🔙|flecha BACK|izquierda atrás
🔚|flecha END|izquierda final
🔛|flecha ON!|señal doble punta palabra encima
🔜|flecha SOON|derecha
🔝|flecha TOP|hacia arriba
🛐|lugar de culto|religión oración
☯️|yin yang|taoísmo religión
✝️|cruz latina|religión cristianismo
☮️|símbolo de la paz
♈|Aries|zodiaco carnero
♉|Tauro|zodiaco toro buey
♊|Géminis|zodiaco gemelos mellizos
♋|Cáncer|zodiaco cangrejo
♌|Leo|zodiaco león
♍|Virgo|zodiaco virgen
♎|Libra|zodiaco justicia escala balanza
♏|Escorpio|zodiaco escorpión
♐|Sagitario|zodiaco arquero
♑|Capricornio|zodiaco cabra
♒|Acuario|zodiaco agua
♓|Piscis|zodiaco pez pescado
⛎|Ofiuco|zodiaco serpiente
🔀|reproducción aleatoria|flechas entrecruzadas cruzado
🔁|repetir|repetición flechas todo música
🔂|repetir una vez|uno repetición flechas música
▶️|reproducir|triángulo flecha botón reproducción
⏩|avance rápido|flecha doble avanzar música botón adelantar
⏭️|avanzar a la pista siguiente|triángulos raya vertical música botón adelantar
⏯️|pausar o reproducir|triángulo pausa música botón
◀️|retroceder|triángulo retroceso izquierda música botón
⏪|retroceso rápido|rebobinar rebobinado izquierda flecha doble música botón
⏮️|última pista|triángulo anterior escena atrás música botón
🔼|triángulo hacia arriba|botón
⏫|triángulo doble hacia arriba|flecha
🔽|botón hacia abajo|triángulo flecha bajar
⏬|triángulo doble hacia abajo|flecha botón bajar
⏸️|pausa|vertical botón barras verticales música
⏹️|detener|parar cuadrado botón música
⏺️|grabar|círculo botón música
⏏️|expulsar|botón música
🎦|filmar|película entretenimiento cine cámara botón
🔅|brillo bajo|tenue señal
🔆|brillo alto|señal brillante
📶|barras de cobertura|teléfono señal móvil celular antena
📳|modo vibración|teléfono celular móvil
📴|celular apagado|teléfono móvil
✖️|multiplicación|signo prohibido marca cancelar
➕|más|suma signo
➖|menos|signo resta
➗|división|signo
♾️|infinito|universal siempre ilimitado
‼️|exclamación doble|sorpresa puntuación
⁉️|exclamación e interrogación
❓|interrogación roja|signo puntuación pregunta
❔|signo de interrogación gris|puntuación pregunta blanca
❕|signo de exclamación gris|puntuación blanca
❗|exclamación roja|signo puntuación
〰️|línea ondulada|ondulado marca sonido largo guion
💱|cambio de divisas|moneda divisa dinero
💲|símbolo de dólar|dinero
♻️|símbolo de reciclaje|universal sólido señal reciclar
⚜️|flor de lis
🔱|emblema de tridente|ancla
📛|identificación con nombre|etiqueta identificativa prendedor
🔰|símbolo japonés de principiante|verde amarillo
⭕|círculo rojo hueco|aro
✅|botón de marca de verificación|check selección listo hecho ok confirmado
☑️|casilla seleccionada|verificación selección marca
✔️|marca de verificación grande|selección
❌|marca de cruz|tachar tachado cancelar
❎|cruz con recuadro|marca casilla botón
➰|bucle|tirabuzón giro
➿|bucle doble
✳️|asterisco de ocho puntas
✴️|estrella de ocho puntas
❇️|chispa
©️|copyright|símbolo signo derechos autor
®️|marca registrada|símbolo signo
™️|marca comercial|símbolo registrada
#️⃣|tecla mayus: #|teclas
*️⃣|tecla mayus: *|teclas
0️⃣|tecla mayus: 0|teclas
1️⃣|tecla mayus: 1|teclas
2️⃣|tecla mayus: 2|teclas
3️⃣|tecla mayus: 3|teclas
4️⃣|tecla mayus: 4|teclas
5️⃣|tecla mayus: 5|teclas
6️⃣|tecla mayus: 6|teclas
7️⃣|tecla mayus: 7|teclas
8️⃣|tecla mayus: 8|teclas
9️⃣|tecla mayus: 9|teclas
🔟|tecla mayus: 10|teclas
🔠|letras latinas mayúsculas|abcd
🔡|letras latinas minúsculas|abcd
🔢|números|dígitos 1234
🔣|símbolos
🔤|alfabeto latino|abc
🅰️|grupo sanguíneo A|tipo
🆎|grupo sanguíneo AB|tipo
🅱️|grupo sanguíneo B|tipo
🆑|botón CL|símbolo borrar cuadrado recuadrado
🆒|botón COOL|mola genial cuadrado
🆓|gratis|símbolo botón free libre cuadrado
ℹ️|información
🆔|símbolo de identificación|identidad id
🆕|botón NEW|nuevo
🆖|botón NG|nuevo
🅾️|grupo sanguíneo tipo O
🆗|botón OK
🅿️|estacionamiento|parking aparcamiento letra
🆘|auxilio|sos socorro símbolo ayuda
🆙|botón UP!|símbolo novedad información arriba
🆚|botón VS|versus símbolo frente contra
🔴|círculo rojo|geometría
🟠|círculo naranja
🟡|círculo amarillo
🟢|círculo verde
🔵|círculo azul|geometría
🟣|círculo morado|púrpura lila
🟤|círculo marrón
⚫|círculo negro|geometría
⚪|círculo blanco|geometría
🟥|cuadrado rojo
🟧|cuadrado naranja
🟨|cuadrado amarillo
🟩|cuadrado verde
🟦|cuadrado azul
🟪|cuadrado morado|púrpura lila
🟫|cuadrado marrón
⬛|cuadrado negro grande|geometría
⬜|cuadrado blanco grande|geometría
◼️|cuadrado negro mediano|geometría
◻️|cuadrado blanco mediano|geometría
◾|cuadrado negro mediano-pequeño|geometría
◽|cuadrado blanco mediano-pequeño|geometría
▪️|cuadrado negro pequeño|geometría
▫️|cuadrado blanco pequeño|geometría
🔶|diamante naranja grande|rombo geometría anaranjado
🔷|diamante azul grande|rombo geometría
🔸|diamante naranja pequeño|rombo geometría anaranjado
🔹|rombo azul pequeño|geometría diamante
🔺|triángulo rojo hacia arriba|geometría
🔻|triángulo rojo hacia abajo|geometría
💠|rombo con pétalo|geometría flor diamante cómic
🔘|botón de opción|radio
🔳|cuadrado negro con borde blanco|botón marco
🔲|cuadrado blanco con borde negro|botón marco
`),
  grupo('Banderas', `
🇵🇪|bandera: Perú
🏁|bandera de cuadros|motor deporte carreras
🚩|bandera triangular|localización informativa ubicación banderín
🎌|banderas cruzadas|japón celebración
🏴|bandera negra|ondear
🏳️|bandera blanca|ondear paz
🏳️‍🌈|bandera del arcoíris|orgullo
🇦🇷|bandera: Argentina
🇧🇴|bandera: Bolivia
🇧🇷|bandera: Brasil
🇨🇦|bandera: Canadá
🇨🇱|bandera: Chile
🇨🇳|bandera: China
🇨🇴|bandera: Colombia
🇨🇷|bandera: Costa Rica
🇨🇺|bandera: Cuba
🇩🇪|bandera: Alemania
🇩🇴|bandera: República Dominicana
🇪🇨|bandera: Ecuador
🇪🇸|bandera: España
🇪🇺|bandera: Unión Europea
🇫🇷|bandera: Francia
🇬🇧|bandera: Reino Unido
🇬🇹|bandera: Guatemala
🇭🇳|bandera: Honduras
🇮🇹|bandera: Italia
🇯🇵|bandera: Japón
🇰🇷|bandera: Corea del Sur
🇲🇽|bandera: México
🇳🇮|bandera: Nicaragua
🇵🇦|bandera: Panamá
🇵🇷|bandera: Puerto Rico
🇵🇹|bandera: Portugal
🇵🇾|bandera: Paraguay
🇸🇻|bandera: El Salvador
🇺🇸|bandera: Estados Unidos
🇺🇾|bandera: Uruguay
🇻🇪|bandera: Venezuela
`),
];

/** Los que dicen todas las palabras buscadas; primero, los que se llaman así. */
export function buscarEmojis(texto: string): Emoji[] {
  const palabras = llano(texto).split(/\s+/).filter(Boolean);
  if (!palabras.length) return [];
  const puntos = (e: Emoji) => (e.busca.startsWith(palabras[0]) ? 0 : llano(e.nombre).includes(palabras[0]) ? 1 : (' ' + e.busca + ' ').includes(' ' + palabras[0] + ' ') ? 2 : 3);
  return GRUPOS_EMOJIS.flatMap((g) => g.emojis)
    .filter((e) => palabras.every((p) => (' ' + e.busca).includes(' ' + p)))
    .sort((a, b) => puntos(a) - puntos(b));
}
