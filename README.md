# ValenMetro 🚇

Aplicación Android **no oficial** para consultar de forma rápida los próximos trenes de **Metrovalencia** en tiempo real, con una interfaz inspirada en los paneles LED de las estaciones.

> ⚠️ **Aviso de no oficialidad.** ValenMetro es un proyecto independiente de TheNorthCode. No está afiliada, asociada, autorizada ni respaldada por Metrovalencia, Ferrocarrils de la Generalitat Valenciana (FGV), la Generalitat Valenciana ni ningún otro organismo público, y no representa a ninguna entidad pública.

**Enlaces**

- 📲 **Google Play:** <https://play.google.com/store/apps/details?id=com.gosplan.valenmetro>

---

## 1. Descripción general

ValenMetro replica la experiencia de una pantalla de estación de metro en el móvil:
muestra las próximas salidas de cada parada (línea, destino y minutos restantes),
con actualización continua y un diseño de alto contraste pensado para leerse de un vistazo.

El proyecto nació para resolver una necesidad concreta —saber cuándo pasa el próximo
tren desde casa, sin abrir las apps oficiales— a partir de la estación de **Torrent
(Valencia)**, y ha evolucionado hasta cubrir toda la red de Metrovalencia.

**Origen de los datos**

- **GTFS estático**: horarios y red (líneas, paradas, trayectos) empaquetados en la app
  para funcionar sin conexión. Fuente: feed público de Metrovalencia distribuido a través
  del Punto de Acceso Nacional de Transporte (NAP) del Ministerio de Transportes.
- **MetroAPI** (`https://metroapi.alexbadi.es`): previsiones en tiempo real e incidencias
  del servicio. Es opcional y, si no está disponible, la app recurre automáticamente a
  los horarios GTFS embebidos.

**Fuentes oficiales de la información**

- Metrovalencia: <https://www.metrovalencia.es>
- Ferrocarrils de la Generalitat Valenciana (FGV): <https://www.fgv.es>
- Punto de Acceso Nacional de Transporte (NAP): <https://nap.transportes.gob.es>

La información se ofrece tal cual, sin garantía de exactitud absoluta. Para decisiones
críticas, consulta siempre las fuentes oficiales indicadas.

## 2. Stack tecnológico

| Área | Tecnología |
|---|---|
| Lenguaje | Kotlin |
| Plataforma | Android nativo (SDK mínimo 26, `compileSdk`/`targetSdk` 36) |
| Build | Gradle 8.11.1 con Kotlin DSL (`build.gradle.kts`) |
| UI | XML layouts + Material Components, vistas nativas (sin Jetpack Compose) |
| Concurrencia | Kotlin Coroutines |
| Red | Ktor Client 2.3 (motor OkHttp) + kotlinx.serialization |
| Arquitectura | MVVM ligero con *service locator* manual (`AppContainer`), sin framework de DI |
| Persistencia | SharedPreferences (ajustes y caché de incidencias) |
| Tests | JUnit4, MockK, Truth, Robolectric (JVM) y Espresso (instrumentados) |

## 3. Instalación y ejecución

**Requisitos**

- JDK 17 o superior.
- Android Studio (recomendado) o el Android SDK por línea de comandos.
- No se requiere backend propio: los horarios viajan dentro de la app.

**Clave de MetroAPI (opcional)**

La app compila y funciona solo con los datos GTFS embebidos. Para obtener previsiones en
tiempo real e incidencias se puede configurar una clave de MetroAPI, que se lee desde
`local.properties` (archivo **no versionado**):

```properties
# local.properties
metroapi.key=TU_CLAVE_AQUI
```

Si no se define la clave, la app arranca igualmente y opera en modo *offline* con GTFS.

**Compilar e instalar**

```bash
# Linux / macOS
./gradlew assembleDebug        # genera el APK de depuración
./gradlew installDebug         # instala en un dispositivo/emulador conectado

# Windows
gradlew.bat assembleDebug
gradlew.bat installDebug
```

El APK de depuración queda en `app/build/outputs/apk/debug/`.

**Ejecutar los tests**

```bash
# Tests unitarios en la JVM
./gradlew :app:testDebugUnitTest

# Tests instrumentados (requieren dispositivo/emulador)
./gradlew :app:connectedDebugAndroidTest
```

**Firma de release (opcional)**

La compilación de release usa un keystore definido en `keystore.properties`
(archivo **no versionado**). Sin él puedes construir y probar la app en modo depuración;
la firma solo es necesaria para publicar en Google Play.

## 4. Estructura del proyecto

```text
ValenMetro/
├── app/
│   ├── build.gradle.kts            # Configuración del módulo (SDK, versiones, dependencias)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/gtfs/         # Datos GTFS estáticos (red y horarios)
│       │   ├── java/com/gosplan/valenmetro/
│       │   │   ├── *.kt             # Activities (tablón, menú, ajustes, líneas, planificador…)
│       │   │   ├── data/            # Repositorios y fuentes de datos (GTFS local + MetroAPI)
│       │   │   ├── data/incidencias/# Avisos de servicio: filtrado, deduplicación y caché
│       │   │   ├── network/         # Cliente Ktor, servicio MetroAPI y DTOs
│       │   │   ├── parser/          # Parser de GTFS
│       │   │   ├── routing/         # Grafo de la red y planificador de rutas (Dijkstra)
│       │   │   ├── location/        # Ubicación y estación más cercana
│       │   │   ├── model/           # Modelos de dominio
│       │   │   └── ui/              # ViewModel y presentación
│       │   └── res/                 # Layouts, temas, colores y textos (es / valencià)
│       ├── test/                    # Tests unitarios JVM
│       └── androidTest/             # Tests de UI (Espresso)
├── docs/
│   └── TECHNICAL_CONTEXT.md         # Contexto técnico y decisiones relevantes
├── CHANGELOG.md                     # Historial de versiones
└── privacy-policy.html              # Política de privacidad
```

## 5. Funcionalidades principales

- **Tablón en tiempo real**: próximas salidas de la parada seleccionada con línea,
  destino y minutos restantes, actualización automática y estilo de panel LED.
- **Estación cercana**: ordena las paradas por distancia a tu ubicación (línea recta) y
  abre la ruta a pie en Google Maps.
- **Planifica tu viaje**: cálculo de la ruta más rápida por la red de Metrovalencia
  (algoritmo de Dijkstra sobre los datos GTFS), con origen por ubicación o manual y
  destino por estación o por dirección.
- **Ver líneas**: las 10 líneas de la red con sus colores oficiales y el recorrido
  completo, parada a parada, de cada destino.
- **Avisos de incidencias**: muestra retrasos, obras y cortes del servicio, filtrando
  el ruido y las alertas meteorológicas no relevantes, y sin duplicados.
- **Temas de color**: ámbar, verde y azul.
- **Bilingüe**: castellano y valencià, con cambio de idioma dentro de la app.
- **Privacidad**: sin login; la ubicación se usa solo en el dispositivo y nunca sale de él.

## 6. Despliegue

La aplicación está publicada en Google Play:

- <https://play.google.com/store/apps/details?id=com.gosplan.valenmetro>

## 7. Documentación adicional

- [`docs/TECHNICAL_CONTEXT.md`](docs/TECHNICAL_CONTEXT.md) — contexto técnico, problemas
  detectados y decisiones de diseño.
- [`CHANGELOG.md`](CHANGELOG.md) — historial de versiones.
- [`privacy-policy.html`](privacy-policy.html) — política de privacidad.

## Autor

Proyecto desarrollado por **TheNorthCode**.
