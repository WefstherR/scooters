# VELTRI · prototipo de tienda (Astro)

Primera versión móvil de la microtienda VELTRI, centrada en el **Scooter Eléctrico E9 Con Amortiguador**.
Compra y WhatsApp están en **modo demostración** (no se cobra nada).

## Páginas

| Dirección | Qué es |
| --- | --- |
| `/` | Portada: foto, nombre, precio, **Comprar** y **WhatsApp**, enlace a la ficha |
| `/scooters/e9/` | Ficha: pestañas **General · Especificaciones · Entrega · Ficha técnica PDF ↗** |
| `/scooters/e9/ficha-tecnica/` | PDF incrustado (se abre en pestaña nueva), con Comprar y WhatsApp siempre visibles |

## Dónde se cambia cada cosa

Casi todo está en **un solo archivo: `src/data/veltri.js`**.

| Quiero cambiar… | Dónde |
| --- | --- |
| Precio | `precio: 249990` (sin puntos) |
| Stock | `stock: null` → `3` (unidades) o `0` (agotado: desactiva Comprar) |
| Nombre | `nombre` y `nombreCorto` |
| Especificaciones | `especificaciones` → completa cada `valor` (deja `null` si no está comprobado) |
| Contenido de la caja | `contenidoCaja: ['Scooter E9', 'Cargador', …]` |
| WhatsApp | `whatsapp: '569XXXXXXXX'` → el botón pasa a abrir WhatsApp directo con `mensajeWhatsapp` |
| Despacho | `entrega.despacho` → `costo` (CLP), `plazo`, `cobertura` |
| Retiro | `entrega.retiro` → `detalle`, `costo` |
| Garantía | `garantia: '…'` |
| Fotos | Copia los archivos en `public/img/e9/` y edita la lista `fotos` (la primera es la principal; escribe un `alt` descriptivo) |
| Ficha técnica PDF | Reemplaza `public/fichas/e9-ficha-tecnica.pdf` y pon `fichaPdfEsBorrador: false` |
| Modo demostración | `modoDemostracion: true` (también agrega `noindex`). Cambiar solo con la pasarela aprobada |
| Colores | `src/styles/global.css`, bloque `:root` |

**Agregar otro modelo:** copia el bloque del E9 dentro de `productos`, cambia `slug` (ej. `'e10'`) y sus datos.
Astro crea solo `/scooters/e10/` y `/scooters/e10/ficha-tecnica/`.

## Comandos

```bash
npm install      # una vez
npm run dev      # vista local en http://localhost:4321
npm run build    # genera dist/ (lo que publica Cloudflare Pages)
```

## Archivos

```
src/data/veltri.js            ← datos editables (fuente única)
src/pages/index.astro         ← portada
src/pages/scooters/[slug]/    ← ficha y página del PDF (una por producto)
src/components/               ← botones, barra de compra, galería, diálogos
src/layouts/Base.astro        ← cabecera, pie y comportamiento (diálogos, galería, pestañas)
src/styles/global.css         ← estilos
public/img/e9/                ← fotos
public/fichas/                ← PDFs de fichas técnicas
```
