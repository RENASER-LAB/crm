# crm-ui — Angular 22 · PWA

Dueño: **P3**. Consola del CRM y escáner de puerta.

- `src/app/core/api/` se **GENERA** desde `contracts/openapi-crm.yaml` con `npm run api:gen`. **No editar a mano.** Si falta un campo, se pide en `contracts/`.
- `features/attendees` lista, detalle, reenviar QR, check-in manual · `features/checkin` escáner, verificación Ed25519 local, cola offline · `features/metrics` panel.

## Comandos

```bash
npm install
npm run api:gen        # regenera core/api desde el contrato
npm start              # http://localhost:4200, proxy /api -> http://localhost:8080
npm run start:lan      # https://<ip-lan>:4200 para el celular de la puerta (la cámara exige HTTPS)
npm run mock           # servidor falso del contrato en :8080 (mientras P2 no tenga controllers)
npm run build          # build de producción con service worker
npm test               # tests unitarios (ng test, jsdom)
```

`src/test-setup.ts` (`setupFiles` del test en `angular.json`) devuelve `localStorage` y
`sessionStorage` a los de jsdom: con Node 25+ el Web Storage propio de Node los tapa. Con Node 24
no cambia nada.

`proxy.conf.json` manda `/api` al backend Spring en `:8080`; no hace falta CORS en el backend.
