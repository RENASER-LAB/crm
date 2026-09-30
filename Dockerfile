# Imagen única con todo dentro: API, consola de Angular, escáner, /entrada y las dos landings.
#
# Va todo junto a propósito. El backend NO tiene CORS configurado, así que servir el front desde
# otro origen rompería el registro desde la landing. Con un solo origen ese problema no existe,
# y de paso el enlace del correo a /entrada es del mismo dominio que la API.
#
#   docker build -t renaser-crm .
#   docker run -p 8080:8080 --env-file .env renaser-crm

# ---------------------------------------------------------------- 1. front (Angular + landings)
FROM node:24-alpine AS front
WORKDIR /app

# Las dependencias en su propia capa: mientras package-lock.json no cambie, Docker reutiliza el
# npm ci entre compilaciones, que es lo que más tarda con diferencia.
COPY crm-ui/package.json crm-ui/package-lock.json ./crm-ui/
RUN cd crm-ui && npm ci --no-audit --no-fund

# El resto del repo con su estructura intacta: construir-landing.mjs resuelve "../../Landing page"
# y ng-openapi-gen lee ../contracts, así que aplanar directorios aquí rompe la compilación.
COPY crm-ui/ ./crm-ui/
COPY ["Landing page/", "./Landing page/"]
COPY contracts/ ./contracts/

# `landing:guion` compila src/landing/registro.ts a crm-ui/public/landing/registro.{js,css}.
# `build` los copia a static/landing/, de donde el backend los lee para montar el HTML final de
# cada campaña: sin ellos, «Descargar HTML final» falla. `landing` inyecta ese mismo guion y el
# consentimiento en el HTML de diseño y lo deja en crm-ui/public/inscribirse, que `build` también
# recoge como asset. Ese orden importa: guion → landings → build.
RUN cd crm-ui && npm run landing:guion && node tools/construir-landing.mjs && npm run build

# ---------------------------------------------------------------- 2. backend (jar con el front dentro)
FROM eclipse-temurin:25-jdk AS back
WORKDIR /app

# El wrapper del repo en vez de una imagen de Maven: fija la versión de Maven igual que en local
# y no depende de que exista una etiqueta oficial para cada JDK nuevo.
COPY mvnw pom.xml ./
COPY .mvn/ ./.mvn/
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY src/ ./src/
# El front compilado entra como recurso estático del jar. SpaFallbackConfig es quien hace que
# /entrada y /escaner devuelvan el index.html en vez de un 404.
COPY --from=front /app/crm-ui/dist/crm-ui/browser/ ./src/main/resources/static/
RUN ./mvnw -B clean package -DskipTests

# ---------------------------------------------------------------- 3. imagen final
FROM eclipse-temurin:25-jre
WORKDIR /app

# Usuario sin privilegios: si algún día alguien encuentra la forma de escribir en el contenedor,
# que no sea como root.
RUN useradd --system --create-home --uid 10001 renaser
USER renaser

COPY --from=back /app/target/*.jar app.jar
# Los dos directorios que la aplicación lee de disco, no del classpath:
#   vault/     -> VaultEventConfigSource (horarios, offsets y plantillas de cada evento)
#   contracts/ -> DocumentacionController sirve openapi-crm.yaml en /openapi.yaml y /docs
COPY vault/ ./vault/
COPY contracts/ ./contracts/

# Informativo: el puerto real lo manda $PORT, que es lo que inyecta Render.
EXPOSE 8080

# ZONA HORARIA: no es cosmética, decide cuándo caduca cada QR.
#
# Las horas de cada día se guardan como LocalTime y `hibernate.jdbc.time_zone: UTC` las convierte
# al escribirlas. Una JVM en America/Lima escribe las 18:00 y lee las 18:00 — es consistente
# consigo misma. Pero una JVM en UTC lee esa misma fila como las 23:00: el `exp` del ticket
# (= fin del día del evento) sale corrido cinco horas y los QR caducan de madrugada, así que
# quien llegue a la puerta se encuentra con un código vencido.
#
# Los contenedores de Render, Railway y compañía arrancan en UTC. Fijar aquí la misma zona que
# usa el resto del sistema (`ZONA_HORARIA`, por defecto America/Lima) es lo que mantiene alineadas
# la escritura y la lectura. Si algún día el evento se muda de país, se cambian las dos a la vez.
ENV TZ=America/Lima
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/urandom -Duser.timezone=America/Lima"

ENTRYPOINT ["java", "-jar", "app.jar"]
