/**
 * Recibos → Google Sheets
 *
 * Este código vive en TU hoja de cálculo y recibe la copia de los comprobantes que envía la app.
 * Pégalo completo en Extensiones → Apps Script, guarda y publícalo como «Aplicación web»:
 *   Ejecutar como: Yo   ·   Quién tiene acceso: Cualquier persona
 *
 * La CLAVE impide que otra persona escriba o lea tus datos. No la compartas.
 */
const CLAVE = '__CLAVE__';

const HOJA = 'Comprobantes';
const RESPALDO = 'Respaldo';

// [título, campo que envía la app, tipo]
const COLUMNAS = [
  ['N.º', 'numero', 'numero'],
  ['Fecha', 'fecha', 'fecha'],
  ['Estado', 'estado', 'texto'],
  ['Cliente', 'cliente', 'texto'],
  ['RUT', 'rut', 'texto'],
  ['Teléfono', 'telefono', 'texto'],
  ['Correo', 'correo', 'texto'],
  ['Productos', 'productos', 'texto'],
  ['SKU', 'sku', 'texto'],
  ['Unidades', 'unidades', 'numero'],
  ['Subtotal', 'subtotal', 'pesos'],
  ['Descuento', 'descuento', 'pesos'],
  ['Total', 'total', 'pesos'],
  ['Forma de pago', 'formaPago', 'texto'],
  ['Efectivo', 'efectivo', 'pesos'],
  ['Transferencia', 'transferencia', 'pesos'],
  ['Link de pago', 'link', 'pesos'],
  ['N.º operación', 'operacion', 'texto'],
  ['Actualizado', 'actualizado', 'fecha'],
];
const FORMATOS = { numero: '0', pesos: '"$"#,##0', fecha: 'dd/mm/yyyy hh:mm' };

function doGet() {
  return ContentService.createTextOutput('Recibos: la hoja está publicada. Copia esta dirección en la app.');
}

function doPost(e) {
  let respuesta;
  try {
    const pedido = JSON.parse(e.postData.contents);
    if (pedido.clave !== CLAVE) {
      respuesta = { ok: false, error: 'clave' };
    } else {
      const candado = LockService.getScriptLock();
      candado.waitLock(25000);
      try {
        respuesta = atender_(pedido);
        SpreadsheetApp.flush();
      } finally {
        candado.releaseLock();
      }
    }
  } catch (err) {
    respuesta = { ok: false, error: 'script', mensaje: String(err) };
  }
  return ContentService.createTextOutput(JSON.stringify(respuesta)).setMimeType(ContentService.MimeType.JSON);
}

function atender_(pedido) {
  const libro = SpreadsheetApp.getActiveSpreadsheet();
  const respaldo = hoja_(libro, RESPALDO, ['N.º', 'Datos para recuperar (no editar)'], ['0'], true);
  const propiedades = PropertiesService.getScriptProperties();
  const cantidad = Math.max(respaldo.getLastRow() - 1, 0);
  const vinculada = propiedades.getProperty('INSTALACION') === pedido.instalacion;

  switch (pedido.accion) {
    case 'estado':
      return { ok: true, comprobantes: cantidad, vinculada: vinculada, hoja: libro.getUrl() };

    case 'vincular':
      propiedades.setProperty('INSTALACION', pedido.instalacion);
      return { ok: true };

    case 'leer': {
      const desde = pedido.desde || 0;
      const tomar = Math.min(cantidad - desde, 200);
      const datos = tomar > 0 ? respaldo.getRange(2 + desde, 2, tomar, 1).getValues() : [];
      return { ok: true, total: cantidad, respaldos: datos.map(function (f) { return String(f[0]).replace(/^'/, ''); }) };
    }

    case 'guardar': {
      // Un teléfono distinto podría pisar los números de otro: solo escribe el vinculado.
      if (!vinculada) return { ok: false, error: 'otra_instalacion' };
      const principal = hoja_(
        libro, HOJA,
        COLUMNAS.map(function (c) { return c[0]; }),
        COLUMNAS.map(function (c) { return FORMATOS[c[2]]; }),
        false
      );
      const zona = libro.getSpreadsheetTimeZone();
      const guardar = pedido.guardar || [];
      escribir_(principal, guardar.map(function (r) { return fila_(r.fila, zona); }));
      escribir_(respaldo, guardar.map(function (r) { return [r.fila.numero, texto_(r.respaldo)]; }));
      borrar_(principal, pedido.borrar || []);
      borrar_(respaldo, pedido.borrar || []);
      return { ok: true };
    }
  }
  return { ok: false, error: 'script', mensaje: 'Acción desconocida: ' + pedido.accion };
}

/** Busca la hoja o la crea con su encabezado y formatos. */
function hoja_(libro, nombre, titulos, formatos, oculta) {
  let hoja = libro.getSheetByName(nombre);
  if (hoja) return hoja;
  hoja = libro.insertSheet(nombre);
  hoja.getRange(1, 1, 1, titulos.length).setValues([titulos])
    .setFontWeight('bold').setBackground('#10140f').setFontColor('#ffffff');
  formatos.forEach(function (formato, i) {
    if (formato) hoja.getRange(2, i + 1, hoja.getMaxRows() - 1, 1).setNumberFormat(formato);
  });
  hoja.setFrozenRows(1);
  if (oculta) hoja.hideSheet();
  return hoja;
}

function fila_(datos, zona) {
  return COLUMNAS.map(function (c) {
    const valor = datos[c[1]];
    if (c[2] === 'texto') return texto_(valor);
    if (c[2] === 'fecha') return valor ? Utilities.parseDate(valor, zona, "yyyy-MM-dd'T'HH:mm") : '';
    return valor;
  });
}

/** El apóstrofo inicial obliga a guardar texto literal: "+56 9…" o "=…" nunca se vuelven fórmulas. */
function texto_(valor) {
  return valor ? "'" + valor : '';
}

/** Número de comprobante → fila donde está. */
function filas_(hoja) {
  const ultima = hoja.getLastRow();
  const mapa = {};
  if (ultima < 2) return mapa;
  hoja.getRange(2, 1, ultima - 1, 1).getValues().forEach(function (f, i) {
    if (f[0] !== '') mapa[Number(f[0])] = i + 2;
  });
  return mapa;
}

/** Actualiza las filas existentes y agrega las nuevas, ordenadas por número. */
function escribir_(hoja, valores) {
  const mapa = filas_(hoja);
  const nuevas = [];
  valores.forEach(function (v) {
    const fila = mapa[v[0]];
    if (fila) hoja.getRange(fila, 1, 1, v.length).setValues([v]);
    else nuevas.push(v);
  });
  if (!nuevas.length) return;
  const ultima = hoja.getLastRow();
  const faltan = ultima + nuevas.length - hoja.getMaxRows();
  if (faltan > 0) hoja.insertRowsAfter(hoja.getMaxRows(), faltan);
  hoja.getRange(ultima + 1, 1, nuevas.length, nuevas[0].length).setValues(nuevas);
  hoja.getRange(2, 1, ultima + nuevas.length - 1, hoja.getLastColumn()).sort(1);
}

function borrar_(hoja, numeros) {
  const mapa = filas_(hoja);
  numeros.map(function (n) { return mapa[n]; })
    .filter(Boolean)
    .sort(function (a, b) { return b - a; })
    .forEach(function (fila) {
      // Google no permite borrar la última fila no fija: se agrega una antes.
      if (hoja.getMaxRows() <= 2) hoja.insertRowsAfter(hoja.getMaxRows(), 1);
      hoja.deleteRow(fila);
    });
}
