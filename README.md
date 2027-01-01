# Recibos — comprobantes de pago para ventas particulares

App nativa para Android que permite a un vendedor particular registrar una venta, generar un
**recibo de pago no tributario** en PDF o imagen (PNG) y compartirlo por WhatsApp, correo u otras apps.

> Este recibo **no es una boleta ni una factura** y no reemplaza documentos tributarios obligatorios.
> La app no se conecta al SII ni procesa pagos. Emitir y compartir funciona sin internet; solo la copia
> opcional en Google Sheets lo usa.

## Funciones del MVP

| Área | Qué incluye |
| --- | --- |
| Inicio | Botón «Nuevo comprobante», resumen (recibido, pendiente, emitidos), historial, buscador por número/cliente/producto/SKU, filtros por **día, semana, mes, año** (con flechas para avanzar y retroceder) o rango libre, y por medio de pago. El resumen se recalcula según el filtro |
| Comprobante | Numeración correlativa automática (0001, 0002…), fecha y hora editables, estado Pagado/Pendiente, varios productos con SKU opcional, descuento fijo, totales automáticos en CLP |
| Cliente | Nombre, RUT (validado con dígito verificador), teléfono/WhatsApp y correo; todos opcionales |
| Pago | Efectivo, transferencia o link de pago, o **pago dividido en 2 o 3 medios** (ej. transferencia + efectivo) con el monto de cada uno; N.º de operación opcional. «Pagado» exige confirmación manual |
| Diseño | Mismo diseño en PDF (A5 vertical) y PNG (1440 px de ancho, alto según contenido). Logo opcional y color de acento. Con títulos o SKU largos se compacta solo para caber en una hoja |
| Tu web y QR | Hoja final del PDF y franja al final del PNG con tu marca, texto de invitación, web y código QR. Todo se edita en Configuración o se desactiva; el QR se genera en el teléfono, sin internet |
| Entrega | Descargar PDF/PNG en `Descargas/Recibos`, compartir por WhatsApp, correo o Android Sharesheet. Nada se envía solo |
| Historial | Volver a exportar sin duplicar, duplicar como nuevo, anular conservando el número, **borrar y rehacer con el mismo número**, editar borradores, marcar pendiente como pagado |
| Guardados | Productos y clientes se guardan solos al emitir y se completan con un toque (sugerencias al escribir o «Elegir guardado»). Se corrigen o borran en «Productos y clientes» |
| Copia en Google Sheets | Cada comprobante emitido, cobrado, anulado o rehecho se actualiza solo en una hoja de tu cuenta. Sirve también para recuperar todo en otro teléfono |
| Vendedor | Nombre comercial, logo, teléfono, correo, mensaje de agradecimiento y apariencia. Cada recibo emitido guarda una copia de estos datos |

**Flujo principal:** Inicio → Nuevo comprobante → Completar datos → Vista previa → Confirmar y emitir → Descargar o compartir.

## Reglas importantes

- El número se asigna **al emitir** (los borradores no consumen números) dentro de una transacción de base de datos.
  Un número nunca se repite ni se reutiliza, aunque el comprobante se anule.
- Un comprobante emitido **no se puede editar**: solo cambiar su estado (anular o marcar como pagado).
- Para corregirlo hay dos caminos:
  - **Anular**: queda en el historial marcado como ANULADO y su número no se reutiliza.
  - **Borrar y rehacer**: se elimina y se abre un borrador con sus mismos datos (y fecha) que, al emitirse,
    recupera el mismo número. Si ese borrador se descarta y era el último número, lo toma el próximo comprobante;
    si era un número intermedio, queda sin usar.
- Pago dividido: entre 2 y 3 medios distintos, cada uno con monto mayor a cero, y la suma debe ser igual al total.
- Las actualizaciones de la base de datos se hacen con migraciones: al instalar una versión nueva se conservan los comprobantes,
  siempre que el APK nuevo esté firmado con la misma llave que el instalado (ver «Actualizar sin perder datos»).
- Con estado **Pendiente** el recibo dice «TOTAL PENDIENTE» y su texto legal aclara que no acredita la recepción de dinero.
- Ajuste a una hoja: primero se reducen las separaciones y luego la letra (hasta un 80 %), sin cortar texto. Si hay tantos
  productos que ni así cabe, vuelve al tamaño normal y sigue en otra hoja.
- La hoja con tu web se guarda con cada comprobante al emitirlo: los emitidos antes no cambian. Un comprobante anulado no la lleva.
- Montos en pesos chilenos, enteros, con punto de miles: `$215.000`.

## Tecnología

Kotlin · Jetpack Compose + Material 3 · MVVM · Room · DataStore · `PdfDocument` · FileProvider · MediaStore · WorkManager · ZXing (QR).
Tipografías de la hoja de marca: Manrope e Inter (licencia OFL, en `app/src/main/assets/licenses`).
Android 10 (API 29) o superior. Único permiso declarado por la app: internet, para la copia en Google Sheets. WorkManager
(envío en segundo plano) agrega los suyos, ninguno de ellos peligroso.

```
app/src/main/java/cl/recibos/app/
├── domain/            Modelos y reglas puras (cálculos, formato CLP, validación) — sin Android
│   ├── model/
│   └── util/
├── data/
│   ├── local/         Room: entidades, DAO, base de datos, mapeadores
│   ├── repository/    ReceiptRepository (numeración, emisión, anulación), CatalogRepository (guardados), SellerRepository (DataStore), filtros
│   ├── sync/          Copia en Google Sheets: cliente, respaldo en JSON, envío en segundo plano
│   └── legacy/        Traslado desde la app anterior
├── export/            ReceiptRenderer (diseño único), BrandSheet (web y QR), QrCode, ReceiptExporter (PDF/PNG/Descargas), ShareIntents, LogoStorage
├── ui/                Pantallas Compose + ViewModels
│   ├── home/          Inicio e historial
│   ├── editor/        Formulario del comprobante
│   ├── receipt/       Vista previa, emisión, descarga y compartir
│   ├── settings/      Datos del vendedor
│   ├── catalog/       Productos y clientes guardados
│   ├── data/          Copia en Google Sheets, traslado y numeración
│   ├── components/    Componentes reutilizables
│   └── theme/
├── AppNavHost (ui/)   Navegación
├── RecibosApp.kt      Contenedor de dependencias
└── MainActivity.kt
```

## Copia automática en Google Sheets

Se configura una vez en **Configuración → Copia y traslado**, donde están los pasos. En resumen:

1. Crea una hoja en [sheets.new](https://sheets.new) con tu cuenta.
2. En la app toca **Enviarme el código** y ábrelo en el computador. Ya incluye tu clave.
3. En la hoja: **Extensiones → Apps Script**, pega el código y guarda.
4. **Implementar → Nueva implementación → Aplicación web**, ejecutar como **Yo**, acceso **Cualquier persona**.
5. Autoriza, copia la URL que termina en `/exec`, pégala en la app y toca **Conectar**.

Cómo funciona:

- Los datos van directo del teléfono a tu hoja, sin servidores intermedios. «Cualquier persona» permite que la app llegue
  sin iniciar sesión, pero el código rechaza todo pedido sin tu clave. **No compartas la URL junto con la clave.**
- Sin internet, los cambios quedan en cola y se envían cuando vuelve. Repetir un envío no duplica filas.
- La pestaña «Comprobantes» se puede filtrar y admite columnas propias a la derecha. Lo que edites en las columnas de la app
  se sobrescribe si ese comprobante cambia, y nunca vuelve al teléfono. «Respaldo» (oculta) sirve para recuperar; no la edites.
- Solo un teléfono escribe a la vez. En otro teléfono, conecta la misma URL y clave (está en el código de la hoja) y la app
  ofrecerá recuperar los comprobantes. No se copian borradores, logos ni los datos del vendedor.

## Traer los datos de la app anterior (1.1.0 o menor)

Desde la 1.2.0 la app usa otro identificador (`cl.veltri.recibos`): se instala **junto a** la antigua, no encima.
**No desinstales la antigua hasta comprobar que todo quedó en la nueva.**

1. Instala la nueva y no emitas nada todavía.
2. Activa la *depuración USB* en el teléfono, conéctalo a un computador con
   [Platform Tools](https://developer.android.com/tools/releases/platform-tools) y ejecuta:
   ```
   adb shell "am force-stop cl.recibos.app; run-as cl.recibos.app tar cf - databases files > /sdcard/Download/recibos-anterior.tar"
   ```
   Solo lee la app antigua: no borra ni cambia nada.
3. En la nueva: **Configuración → Copia y traslado → Elegir archivo** → `recibos-anterior.tar`.
4. Compara cantidad, totales y el último número. Borra el `.tar` de Descargas: contiene datos de tus clientes.

## Compilar e instalar

### Opción A — Android Studio (recomendada)

1. Instala [Android Studio](https://developer.android.com/studio) (Ladybug o posterior).
2. **File → Open** y elige esta carpeta. Espera a que termine la sincronización de Gradle.
3. Conecta tu teléfono con la *depuración USB* activada (o crea un emulador) y presiona ▶ **Run**.
4. Para obtener un APK: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
   El archivo queda en `app/build/outputs/apk/debug/app-debug.apk`.

### Opción B — Línea de comandos

Requiere JDK 17+ y el Android SDK (con `ANDROID_HOME` definido o un archivo `local.properties` con `sdk.dir=...`).

```bash
./gradlew testDebugUnitTest   # pruebas
./gradlew assembleDebug       # APK instalable → app/build/outputs/apk/debug/app-debug.apk
```

Para instalarlo, copia el APK al teléfono y ábrelo (Android pedirá permitir «instalar apps desconocidas»),
o usa `adb install app/build/outputs/apk/debug/app-debug.apk`.

### Opción C — Desde GitHub, sin instalar nada

Cada push ejecuta el flujo **Android** (`.github/workflows/android.yml`): corre las pruebas, compila el APK
y lo deja descargable en la pestaña **Actions → (última ejecución) → Artifacts → recibos-debug-apk**.
También publica muestras de comprobantes generados (`muestras-comprobantes`).

### Tu llave de firma (para actualizar siempre sin perder datos)

1. Crea una llave una sola vez:
   `keytool -genkey -v -keystore recibos.jks -keyalg RSA -keysize 2048 -validity 10000 -alias recibos`
2. Crea `keystore.properties` en la raíz (está en `.gitignore`, **no lo subas**):
   ```properties
   storeFile=recibos.jks
   storePassword=tu_clave
   keyAlias=recibos
   keyPassword=tu_clave
   ```
3. Con ese archivo presente, tanto `assembleDebug` como `assembleRelease` firman con tu llave. Guarda `recibos.jks` y
   `keystore.properties` en un lugar privado y seguro: sin ellos no se puede actualizar la app instalada.
4. `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk` (reducido con R8).

### Actualizar sin perder datos

Android solo instala una versión nueva encima de la anterior si ambas tienen la **misma firma**. Sin `keystore.properties`,
los APK se firman con una llave de prueba distinta en cada computador (también los de GitHub): el teléfono los rechaza como
actualización, y **desinstalar borra los comprobantes**. Para uso diario instala solo APK firmados con tu llave.

## Pruebas

`app/src/test` contiene pruebas que se ejecutan en el computador (JUnit + Robolectric):

- `ReceiptCalculatorTest`: subtotales, descuentos, límites y desbordes.
- `FormattersTest`: formato CLP, número `0001`, nombre `RECIBO-0001-20261123.pdf`, teléfono → WhatsApp.
- `ReceiptValidatorTest`: validaciones del formulario, RUT y pago dividido.
- `RutTest`: dígito verificador y formato del RUT.
- `MigrationTest`: actualizar desde la versión anterior conserva los comprobantes.
- `WebAddressTest` y `DateFilterTest`: direcciones web para el QR; rangos y textos de día, semana, mes y año.
- `ScreensTest`: usa las pantallas reales (filtrar por mes, configurar la web, escribir un SKU) y deja capturas en `app/build/screens/`.
- `ReceiptNumberingTest`: numeración correlativa con Room real (borradores sin número, anulados no reutilizados,
  emitidos inmutables, duplicar, borrar y rehacer, pago dividido, búsqueda y filtros).
- `ReceiptExportTest`: textos largos en una sola hoja, lectura real del QR, paginación A5 sin cortar filas, PNG de alta resolución y re-exportación sin duplicados.
  Deja muestras visuales en `app/build/receipt-samples/`.

- `SyncRepositoryTest`: envío, cambios, borrado, recuperación en otro teléfono y errores, contra un servidor que imita a Google.
- `LegacyImporterTest`: traslado desde las versiones 1, 2 y 3 de la base de datos. `CatalogRepositoryTest`: productos y clientes guardados.
- `app/src/test/sheets/google-sheets.test.js`: ejecuta el código de la hoja con los pedidos reales de la app
  (`node --test app/src/test/sheets/google-sheets.test.js`, después de las pruebas anteriores).

`app/src/androidTest` corre en un teléfono o emulador: `LegacyImportInstrumentedTest` (lee el archivo que genera `run-as … tar`),
`CatalogInstrumentedTest` (editar un guardado) y `ReceiptPdfInstrumentedTest`, que genera PDFs reales y los vuelve a abrir para
comprobar tamaño A5 y paginación. Usa el motor PDF nativo de Android, por eso corre en un teléfono o emulador:
`./gradlew connectedDebugAndroidTest` (en GitHub Actions corre automáticamente en un emulador).

## Almacenamiento y privacidad

- Copia en Google Sheets: apagada hasta que la conectas. Envía los comprobantes completos, incluidos nombre, RUT, teléfono y correo del cliente.
- Comprobantes: base de datos local Room (`recibos.db`). Datos del vendedor: DataStore.
- Logo: copia reducida en el almacenamiento privado de la app.
- Archivos para compartir: caché privada (`cache/exports`), expuesta temporalmente solo mediante FileProvider.
- Descargas: `Descargas/Recibos` vía MediaStore (no requiere permisos en Android 10+). Si el archivo ya existe se reemplaza.

## Próximas mejoras sugeridas

Reporte mensual en la hoja de Google,
textos en `strings.xml` para traducir la app.
