# Generador de landings (specs/010-generador-landings del CRM): el panel (Fastify), el agente diseñador
# (Claude Agent SDK) y el sitio (Astro), con Chromium para la revisión automática (Playwright).
# Contexto: esta carpeta. docker build -f landing-service/Dockerfile -t renaser-landings:local landing-service
FROM node:22-bookworm-slim

# git: lo usa el Claude Agent SDK; ffmpeg: videos de los eventos; DejaVu: textos de la hoja de fotos (sharp).
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates git ffmpeg fonts-dejavu-core \
 && rm -rf /var/lib/apt/lists/*

ENV PLAYWRIGHT_BROWSERS_PATH=/ms-playwright \
    HOST=0.0.0.0 \
    PUERTO=8790 \
    RN_LOG=1
WORKDIR /app

# Dependencias primero: cambian poco y la capa se reutiliza. Los paquetes usan contratos con file:../contratos.
COPY contratos/package.json contratos/package-lock.json contratos/
COPY sitio/package.json sitio/package-lock.json sitio/
COPY agente/package.json agente/package-lock.json agente/
COPY panel/package.json panel/package-lock.json panel/
RUN for p in contratos sitio agente panel; do (cd $p && npm ci --no-audit --no-fund --loglevel=error) || exit 1; done \
 && cd agente && npx playwright install --with-deps chromium \
 && rm -rf /root/.npm /var/lib/apt/lists/*

COPY . .

# Lo que el panel escribe y tiene que sobrevivir a una imagen nueva va en volúmenes (deploy/compose.yaml):
# sitio/src/eventos, trabajo, salida y marca. La primera vez se llenan con lo que trae la imagen.
EXPOSE 8790
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s CMD node -e "fetch('http://127.0.0.1:8790/api/estado').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"
WORKDIR /app/panel
CMD ["npm", "start"]
