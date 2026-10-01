# Feature: Tablón como pantalla principal + footer parpadeante + MENÚ/SALIR

## Objetivo
Devolver el tablón (MainActivity) al rol de pantalla principal/launcher, restaurar el
pie "APP creada por TheNorthCode" con su animación de parpadeo, sustituir el botón
VOLVER por MENÚ + SALIR, y dotar al menú (HomeActivity) de iconos con leyenda para
ajustes e información.

## Problema / Por qué
Desde la feature trip-planner-home, el launcher es HomeActivity y el tablón quedó
como pantalla secundaria con un botón VOLVER y sin el pie personal. El usuario usa la
app sobre todo como tablón: quiere que abrir el icono muestre los trenes directamente,
con el footer parpadeante que tenía la v2.5.2 y una salida explícita.

## Decisiones de diseño (acordadas con el usuario)
- Tablón = launcher (HomeActivity pasa a actividad normal, accesible vía MENÚ).
- Footer `personal_message` restaurado bajo `lastUpdate`, con `R.anim.blink` y guard
  de `ANIMATOR_DURATION_SCALE` (respeto a accesibilidad), tal cual develop (v2.5.2).
- VOLVER → fila de dos botones: MENÚ (abre HomeActivity) y SALIR (finishAffinity).
- MENÚ = `startActivity(HomeActivity)` simple: con Main singleTask como raíz, lanzar
  Main desde el menú colapsa Home (no hay riesgo de stack duplicado).
- Home conserva sus 3 opciones, su SALIR y su footer; sus botones Info/Ajustes pasan
  de texto a icono (ic_info/ic_settings, sin tint) + leyenda ("Información"/"Ajustes").
- El usuario preguntó versión solo por curiosidad (sin acción): propuesta 2.6.0 /
  versionCode 18; el bump queda para el release.

## Alcance autorizado
- Rama `feature/trip-planner` (continúa la feature anterior; push/merge siguen siendo
  decisión del usuario).
- Modificados: AndroidManifest.xml (launcher swap), activity_main.xml +
  layout-land/activity_main.xml (footer + botones), MainActivity.kt, activity_home.xml,
  HomeActivity.kt, strings es/ca (menu_button, info_label), CHANGELOG.md.
- Sin dependencias nuevas. LayoutParityTest exige simetría portrait/landscape.

## Restricciones
- TDD: sin modo estricto (convención del proyecto); la suite existente debe seguir
  verde: `gradlew :app:testDebugUnitTest --no-daemon` (salida a temp, nunca truncar).
- i18n: todo string nuevo en values (es) y values-ca.
- Commit: un work-unit (la reorganización es una sola decisión de UX), Conventional
  Commits, sin atribución AI.
- RDD nativo: on. Tras el commit: `gentle-ai review assess --base-ref
  d8c649737cf89fd3e4ccbcf226f986b75484be57 --committed-only` (última frontera revisada
  del lineage previo) y seguir su veredicto. Nota: 22fd386 (feed) y 6a76be9 (mock fix)
  quedaron dentro del slice pendiente tras el abandon de review-dd270c99aedae5d1;
  el transporte de reviewers falló 6 veces ayer para ese candidato.

## Checklist
- [x] R1: Tablón launcher + footer con blink + fila MENÚ/SALIR (manifest, 2 layouts,
      MainActivity, strings) — ruta: inline (override, transporte) — commit: 395ff36
- [x] R2: Menú con iconos + leyenda (activity_home.xml, HomeActivity, strings) —
      ruta: inline (override, transporte) — commit: 395ff36 (mismo work-unit, decisión
      de UX única)
- [x] R3: CHANGELOG [Sin publicar] + suite verde + install emulador — commit: 395ff36
      (CHANGELOG incluido; verificación: :app:testDebugUnitTest BUILD SUCCESSFUL,
      :app:installDebug OK en emulator-5554, topResumedActivity=.MainActivity tras
      abrir el launcher)

## Criterios de aceptación
- El icono del launcher abre el tablón directamente.
- El footer parpadea (con animaciones del sistema activadas) y respeta su desactivación.
- MENÚ abre el menú; SALIR cierra la app; ambos en portrait y landscape.
- El menú mantiene 3 opciones + iconos con leyenda + SALIR + footer.
- Suite completa en verde; LayoutParityTest en verde.

## Registro de rutas por tarea
| Tarea | Ruta | Evidencia del trigger |
|-------|------|----------------------|
| R1-R2 | delegado (intent) → inline (override) | writer trigger: 10 archivos; Task devuelto `Task cancelled` (transporte), pero el trabajo quedó aplicado en disco — mismo patrón que T0 de trip-planner-home; verificado diff completo contra spec + suite |
| R3 | inline | mechanical (CHANGELOG + comandos de verificación) |

## Review (RDD)
- assess post-commit 395ff36 (base d8c6497): risk=high, review_due=true
  (high_risk; 219.958 líneas del slice — domina el feed 22fd386, el rediseño son
  ~197 líneas UI).
- Preflight STATUS en curso; resultado: (pendiente — actualizar al cerrar).

## Próximo paso
Cerrar el candidato de review (consent → collect → acknowledge) o dejarlo documentado
según decida el usuario.
