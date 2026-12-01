// =====================================================================
//  VELTRI · DATOS EDITABLES (fuente única)
//  ---------------------------------------------------------------------
//  Aquí se cambia todo lo que ve el comprador: precio, stock, fotos,
//  especificaciones, entrega, garantía y WhatsApp.
//  Regla: si un dato no está confirmado, déjalo en `null`.
//  La página muestra entonces "Por confirmar" en vez de inventarlo.
// =====================================================================

export const tienda = {
  nombre: 'VELTRI',
  dominio: 'https://www.veltri.cl',

  // true = recorrido de compra en demostración (no cobra) y página con noindex.
  // Cambiar a false solo cuando la pasarela de pago esté conectada y aprobada.
  modoDemostracion: true,

  // WhatsApp comercial: solo dígitos, con código de país. Ejemplo: '56912345678'.
  // Mientras sea null, el botón abre un aviso de "número pendiente".
  whatsapp: null,

  entrega: {
    retiro: {
      titulo: 'Retiro en La Cisterna',
      detalle: 'Lugar y horario a coordinar después de la compra.',
      costo: 0, // 0 = sin costo. Confirmar.
    },
    despacho: {
      titulo: 'Despacho',
      detalle: 'El costo y el plazo se confirman según tu comuna.',
      costo: null,     // número en CLP cuando esté confirmado, ej. 5990
      plazo: null,     // ej. '2 a 4 días hábiles'
      cobertura: null, // ej. 'Región Metropolitana'
    },
  },

  // Garantía: texto confirmado, ej. '6 meses por defectos de fabricación'.
  garantia: null,
};

export const productos = [
  {
    slug: 'e9', // dirección de la ficha: /scooters/e9/
    nombre: 'Scooter Eléctrico E9 Con Amortiguador',
    nombreCorto: 'Scooter E9',
    precio: 249990,          // CLP, sin puntos
    precioEsReferencia: true, // muestra "precio de referencia" junto al precio
    stock: null,             // null = por confirmar · 0 = agotado · 3 = 3 unidades
    destacado: true,         // el producto que aparece en la portada

    descripcion: null, // texto corto de venta, cuando esté validado

    // Ficha técnica completa (PDF). Reemplaza el archivo en /public/fichas/
    // y cambia `fichaPdfEsBorrador` a false cuando sea la ficha real.
    fichaPdf: '/fichas/e9-ficha-tecnica.pdf',
    fichaPdfEsBorrador: true,

    // Fotos: archivos en /public/img/e9/. La primera es la principal.
    // `alt` describe la foto para lectores de pantalla.
    fotos: [
      { src: '/img/e9/tres-cuartos.webp', ancho: 1200, alto: 1490, alt: 'Scooter E9 negro con detalles verde lima, vista de tres cuartos sobre fondo blanco' },
      { src: '/img/e9/lateral.webp', ancho: 1200, alto: 1490, alt: 'Scooter E9 visto de costado, con manillar, plataforma y ambas ruedas' },
      { src: '/img/e9/plegado.webp', ancho: 802, alto: 667, alt: 'Scooter E9 plegado, apoyado en el suelo' },
      { src: '/img/e9/frontal.webp', ancho: 802, alto: 658, alt: 'Vista frontal de la rueda delantera y la horquilla con amortiguadores' },
      { src: '/img/e9/manillar-pantalla.webp', ancho: 1200, alto: 1490, alt: 'Manillar con pantalla LED, timbre y manilla de freno' },
      { src: '/img/e9/amortiguador-delantero.webp', ancho: 781, alto: 974, alt: 'Detalle de la rueda delantera con amortiguador' },
      { src: '/img/e9/rueda-trasera-freno-disco.webp', ancho: 781, alto: 974, alt: 'Detalle de la rueda trasera con freno de disco y reflectante' },
      { src: '/img/e9/manillar-luz-delantera.webp', ancho: 782, alto: 974, alt: 'Parte alta del manillar con luz delantera' },
    ],

    // Especificaciones: completa `valor` solo con datos comprobados.
    especificaciones: [
      {
        grupo: 'Rendimiento',
        items: [
          { etiqueta: 'Velocidad máxima', valor: null },
          { etiqueta: 'Autonomía', valor: null },
          { etiqueta: 'Pendiente máxima', valor: null },
        ],
      },
      {
        grupo: 'Motor y batería',
        items: [
          { etiqueta: 'Motor', valor: null },
          { etiqueta: 'Batería', valor: null },
          { etiqueta: 'Tiempo de carga', valor: null },
        ],
      },
      {
        grupo: 'Seguridad y manejo',
        items: [
          { etiqueta: 'Frenos', valor: null },
          { etiqueta: 'Suspensión', valor: null },
          { etiqueta: 'Neumáticos', valor: null },
          { etiqueta: 'Luces', valor: null },
        ],
      },
      {
        grupo: 'Medidas',
        items: [
          { etiqueta: 'Peso del scooter', valor: null },
          { etiqueta: 'Carga máxima', valor: null },
          { etiqueta: 'Dimensiones abierto', valor: null },
          { etiqueta: 'Dimensiones plegado', valor: null },
        ],
      },
    ],

    // Contenido de la caja: lista confirmada, ej. ['Scooter E9', 'Cargador'].
    // null = por confirmar.
    contenidoCaja: null,

    mensajeWhatsapp: 'Hola, ¿sigue disponible el Scooter Eléctrico E9 Con Amortiguador?',
  },
];

// ---------------------------------------------------------------------
//  Ayudas (no hace falta editarlas)
// ---------------------------------------------------------------------

export const clp = (monto) => '$' + monto.toLocaleString('es-CL');

export const productoDestacado = productos.find((p) => p.destacado) ?? productos[0];

export const enlaceWhatsapp = (mensaje) =>
  tienda.whatsapp
    ? `https://wa.me/${tienda.whatsapp}?text=${encodeURIComponent(mensaje)}`
    : null;

export const textoDisponibilidad = (stock) => {
  if (stock === null || stock === undefined) return 'Por confirmar';
  if (stock === 0) return 'Agotado';
  return stock === 1 ? 'Disponible · 1 unidad' : `Disponible · ${stock} unidades`;
};
