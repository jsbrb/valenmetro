# Feature: Marquee de destinos en el tablón (intento de fuente VT323 revertido)

## Objetivo
Los destinos largos del tablón scrollean horizontalmente (marquee), como los
paneles de estación reales, en vez de truncarse con "…". Incluye el historial
del intento de fuente dot-matrix VT323, rechazado por el propietario y
revertido antes del merge.

## Problema / Por qué
item_train truncaba destinos con ellipsize=end. docs_propios/mejoras.md:
"Animación de scroll" (ítem 6) y "Fuentes personalizadas" (ítem 5).

## Decisiones de diseño (acordadas con el usuario)
- Marquee nativo Android (item_train portrait + land): ellipsize=marquee +
  marqueeRepeatLimit=marquee_forever + singleLine en XML; el estado
  `isSelected = true` que arma el marquee se setea en
  MainActivity.createTrainRow (android:selected NO existe como atributo XML —
  AAPT: attribute not found).
- FUENTE VT323 REVERTIDA (decisión del usuario, 2026-11-08): "lo de la
  tipografía no me gusta". El tablón conserva la fuente monospace del sistema.
  El intento completo (estilos, overrides, ttf, licencia) se descartó
  reescribiendo la rama local sin push/merge; el historial queda en este Log.
- La fuente NO vuelve a intentarse sin nueva instrucción del usuario.
  "Fuentes personalizadas" en mejoras.md vuelve a pendiente con nota.

## Alcance autorizado
- Rama feature/led-font-marquee (reconstruida sobre develop 56ec7f5).
- Modificados: item_train.xml (portrait+land), MainActivity.kt (1 línea),
  BoardMarqueeTest.kt (nuevo), CHANGELOG.md, docs_propios/mejoras.md.
- Sin dependencias nuevas. Sin strings nuevas. Sin fuente embebida.

## Restricciones
- TDD: tests en el mismo commit; BoardMarqueeTest con Robolectric sdk 34
  (marquee en ambas orientaciones vía qualifiers="land").
- Comandos: gradlew SIEMPRE --no-daemon, salida a temp.
- Commits work-unit. Conventional Commits.
- Verificación en emulador Pixel_9 ANTES del merge: marquee visible con
  overflow forzado (font_scale 2.0 — escenario real de accesibilidad), dos
  capturas separadas ~6s con el texto en posiciones distintas; luego
  font_scale restaurado a 1.0.
- Merge --no-ff a develop tras visto bueno del usuario sobre la demo;
  sin push ni release (decisión posterior del usuario).

## Checklist
- [x] Marquee XML portrait + land + isSelected en createTrainRow — (verde)
- [x] BoardMarqueeTest (portrait + land) verde
- [x] Suite completa verde — testDebugUnitTest --no-daemon EXIT=0 (commit d84c7b3)
- [x] Demo emulador: marquee scrolleando con font_scale 2.0 — capturas c.png
      ("Avinguda", scroll avanzado) y d.png ("Torrent A", otra fase del ciclo),
      separadas ~7s: texto en posiciones distintas = movimiento confirmado
- [x] Restaurar font_scale 1.0 + captura tablón normal (e.png: monospace de
      siempre, 8 trenes, acentos OK, sin scroll — nada desborda, correcto)
- [x] Docs: CHANGELOG + mejoras.md — (commit docs)
- [ ] Merge --no-ff a develop (tras visto bueno) — (pending)

## Log
- L1 (2026-11-08): "Ostras, me interesan los puntos 5 y 6. Pero para ello,
  para empezar la implementación, vamos a partir desde la rama develop y
  vamos a crear una rama para ellos, para que podamos luego después levantar
  la aplicación, ver el resultado, cuadrar si hay algo que cuadra y una vez
  que esté cuadrado, hacer los merge a develop." + "sí" (visto bueno al plan;
  fuente VT323 solo en el tablón, elegida por el usuario entre dos opciones).
- L1a (2026-11-08): Verificado en git --all: una memoria de 2026-05-19
  registraba "VT323 en toda la app" pero ese trabajo NUNCA llegó al repo
  (cero trazas en todas las ramas). Se marca como superseded.
- L2 (2026-11-08): RED observado (3 fallos esperados). Corrección durante
  GREEN: android:selected no es un atributo XML válido (error AAPT) →
  isSelected=true pasa a createTrainRow en MainActivity.
- L3 (2026-11-08): GREEN + suite verde del intento completo (fuente VT323 +
  marquee, commits d3fe1e2 + ba4621b, sin pushear). RDD assess: medium
  (executable_change), review_due=false under_budget.
- L4 (2026-11-08): Feedback del usuario tras ver la app: "lo de la tipografía
  no me gusta y el scroll horizontal no lo veo por ningún lado". Diagnóstico
  con capturas: (a) VT323 funciona y renderiza acentos (Llíria, Marítim,
  MENÚ) pero el propietario rechaza el estilo; (b) el marquee está bien
  configurado pero en Torrent NINGÚN destino desborda (nombres cortos +
  VT323 estrecha) — no hay nada que scrollear a escala 1.0 ni 1.3. Decisión
  del usuario: REVERTIR la fuente, conservar el marquee. Rama reconstruida
  sobre develop 56ec7f5 (reset --hard, commits locales sin push): solo
  marquee. Pendiente: demo con font_scale 2.0 (desborda "Torrent Avinguda")
  para que el marquee sea observable.
- L5 (2026-11-08): Demo exitosa en Pixel_9 (Android 17). Con font_scale 2.0
  "Torrent Avinguda" desborda y el marquee scrollea: captura c muestra
  "Avinguda" (el prefijo ya salió por la izquierda) y 7s después la captura d
  muestra "Torrent A" (fase distinta del ciclo). font_scale restaurado a 1.0;
  tablón normal verificado (monospace, acentos, sin scroll). Commit feature:
  d84c7b3. RDD assess v2: medium (executable_change), review_due=false
  under_budget — pendiente en el slice.
