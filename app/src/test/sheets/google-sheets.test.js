// Ejecuta el código real de la hoja (google-sheets.gs) con una imitación de Google Sheets y los
// pedidos reales que deja SyncRepositoryTest en app/build/sync-samples.
// Uso: ./gradlew testDebugUnitTest && node --test app/src/test/sheets/google-sheets.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const app = path.resolve(__dirname, '../../..');
const code = fs.readFileSync(path.join(app, 'src/main/assets/google-sheets.gs'), 'utf8');
const KEY = 'ABCDE-FGHJK';

class Range {
  constructor(sheet, row, col, rows, cols) { Object.assign(this, { sheet, row, col, rows, cols }); }
  getValues() {
    return Array.from({ length: this.rows }, (_, r) =>
      Array.from({ length: this.cols }, (_, c) => this.sheet.cells[this.row - 1 + r]?.[this.col - 1 + c] ?? ''));
  }
  setValues(values) {
    assert.equal(values.length, this.rows);
    values.forEach((line, r) => {
      assert.equal(line.length, this.cols);
      line.forEach((value, c) => {
        assert.ok(value !== undefined && value !== null, `celda vacía en ${r},${c}`);
        assert.ok(!/^[=+]/.test(String(value)), `se interpretaría como fórmula: ${value}`);
        const row = (this.sheet.cells[this.row - 1 + r] ??= []);
        row[this.col - 1 + c] = typeof value === 'string' && value.startsWith("'") ? value.slice(1) : value;
      });
    });
    return this;
  }
  sort(column) {
    const index = column - this.col;
    const values = this.getValues().sort((a, b) => a[index] - b[index]);
    values.forEach((line, r) => line.forEach((v, c) => { this.sheet.cells[this.row - 1 + r][this.col - 1 + c] = v; }));
  }
  setNumberFormat() { return this; }
  setFontWeight() { return this; }
  setBackground() { return this; }
  setFontColor() { return this; }
}

class Sheet {
  constructor(maxRows) { this.cells = []; this.maxRows = maxRows; this.frozen = 0; this.hidden = false; }
  used(row) { return (row ?? []).some((v) => v !== '' && v !== undefined); }
  getLastRow() { return this.cells.findLastIndex((r) => this.used(r)) + 1; }
  getLastColumn() { return Math.max(0, ...this.cells.map((r) => (r ?? []).findLastIndex((v) => v !== '' && v !== undefined) + 1)); }
  getMaxRows() { return this.maxRows; }
  getRange(row, col, rows = 1, cols = 1) {
    assert.ok(row >= 1 && col >= 1 && rows >= 1 && cols >= 1 && row + rows - 1 <= this.maxRows, 'rango fuera de la hoja');
    return new Range(this, row, col, rows, cols);
  }
  insertRowsAfter(_, count) { this.maxRows += count; }
  deleteRow(row) {
    assert.ok(this.maxRows - 1 > this.frozen, 'Google no permite borrar todas las filas no fijas');
    this.cells.splice(row - 1, 1);
    this.maxRows--;
  }
  setFrozenRows(n) { this.frozen = n; }
  hideSheet() { this.hidden = true; }
}

function spreadsheet(maxRows = 3) {
  const sheets = {};
  const properties = {};
  const book = {
    getSheetByName: (name) => sheets[name] ?? null,
    insertSheet: (name) => (sheets[name] = new Sheet(maxRows)),
    getSpreadsheetTimeZone: () => 'America/Santiago',
    getUrl: () => 'https://docs.google.com/spreadsheets/d/1/edit',
  };
  const context = vm.createContext({
    SpreadsheetApp: { getActiveSpreadsheet: () => book, flush() {} },
    LockService: { getScriptLock: () => ({ waitLock() {}, releaseLock() {} }) },
    PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => properties[k] ?? null, setProperty: (k, v) => { properties[k] = v; } }) },
    Utilities: {
      parseDate: (text, zone, format) => {
        assert.equal(format, "yyyy-MM-dd'T'HH:mm");
        assert.match(text, /^\d{4}-\d\d-\d\dT\d\d:\d\d$/);
        return `${zone} ${text}`;
      },
    },
    ContentService: {
      MimeType: { JSON: 'json' },
      createTextOutput: (text) => ({ text, setMimeType() { return this; } }),
    },
  });
  vm.runInContext(code.replace('__CLAVE__', KEY), context);
  const post = (body) => JSON.parse(context.doPost({ postData: { contents: JSON.stringify(body) } }).text);
  return { sheets, post };
}

const requests = JSON.parse(fs.readFileSync(path.join(app, 'build/sync-samples/guardar.json'), 'utf8'));
const call = (accion, extra = {}) => ({ clave: KEY, instalacion: 'telefono-1', accion, ...extra });
const receipt = (numero) => ({ fila: { ...requests.at(-1).guardar[0].fila, numero }, respaldo: `{"number":${numero}}` });
const numbers = (sheet) => sheet.cells.slice(1).map((r) => r[0]);

test('los pedidos reales de la app crean la hoja y el respaldo', () => {
  const { sheets, post } = spreadsheet();
  for (const request of requests) assert.equal(post(request).ok, true);

  const [header, row] = sheets.Comprobantes.cells;
  const cell = (title) => row[header.indexOf(title)];
  assert.equal(cell('N.º'), 1);
  assert.equal(cell('Fecha'), 'America/Santiago 2026-12-30T18:05');
  assert.equal(cell('Teléfono'), '+56 9 1234 5678');
  assert.equal(cell('Productos'), 'Scooter "E5"; 2 × Casco');
  assert.equal(cell('Unidades'), 3);
  assert.equal(cell('Total'), 430000);
  assert.equal(cell('Transferencia'), 230000);
  assert.equal(cell('Efectivo'), 200000);
  assert.equal(cell('Link de pago'), 0);
  assert.equal(cell('N.º operación'), 'OP-9');
  assert.equal(sheets.Respaldo.hidden, true);

  const { total, respaldos } = post(call('leer', { desde: 0 }));
  assert.equal(total, 2);
  assert.deepEqual(respaldos, requests.at(-1).guardar.map((r) => r.respaldo));
});

test('reenviar no duplica, ordena por número y conserva columnas propias', () => {
  const { sheets, post } = spreadsheet();
  post(call('vincular'));
  post(call('guardar', { guardar: [receipt(3), receipt(1)], borrar: [] }));
  const main = sheets.Comprobantes;
  main.cells[2][25] = 'mi nota del 3';
  post(call('guardar', { guardar: [receipt(2), receipt(3)], borrar: [] }));
  assert.deepEqual(numbers(main), [1, 2, 3]);
  assert.equal(main.cells[3][25], 'mi nota del 3');
});

test('borra varias filas, incluso la última', () => {
  const { sheets, post } = spreadsheet();
  post(call('vincular'));
  post(call('guardar', { guardar: [1, 2, 3].map(receipt), borrar: [] }));
  assert.equal(post(call('guardar', { guardar: [], borrar: [1, 3, 99] })).ok, true);
  assert.deepEqual(numbers(sheets.Comprobantes), [2]);
  assert.equal(post(call('guardar', { guardar: [], borrar: [2] })).ok, true);
  assert.equal(post(call('estado')).comprobantes, 0);
});

test('rechaza claves incorrectas y teléfonos no vinculados', () => {
  const { sheets, post } = spreadsheet();
  assert.deepEqual(post({ ...call('leer'), clave: 'x' }), { ok: false, error: 'clave' });
  assert.deepEqual(sheets, {});
  assert.equal(post(call('guardar', { guardar: [receipt(1)] })).error, 'otra_instalacion');
  post(call('vincular'));
  assert.equal(post(call('estado')).vinculada, true);
  assert.equal(post({ ...call('estado'), instalacion: 'telefono-2' }).vinculada, false);
  assert.equal(post(call('otra')).error, 'script');
});
