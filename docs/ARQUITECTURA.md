# Arquitectura

| Módulo pedido | Carpeta | Android |
|---|---|---|
| Módulo principal | `app` | Sí |
| Interfaz gráfica | `ui` | Sí (Compose) |
| Visualización 2D | `render2d` | Sí (Canvas) |
| Visualización 3D | `render3d` | Sí (OpenGL ES 3.0) |
| Editor de mapas | `editor-map` | No |
| Editor de objetos | `editor-objects` | No |
| Editor de texturas | `editor-textures` | No |
| Editor de colisiones | `editor-collision` | No |
| Administrador de proyectos | `projects` | No |
| Importador | `importers` | No |
| Conversión | `conversion` | No |
| Exportadores PS1 y PS2 | `exporters` | No |
| Modelo, geometría, imágenes y formato | `core` | No |
| Pruebas y ejemplos | `pruebas` | No |

## Decisiones

- **Proyecto inmutable.** Cada edición es una función `Project -> Project`. Deshacer guarda referencias, y las versiones comparten mallas y texturas.
- **Lógica separada de Android.** Todo lo que modifica datos corre en cualquier JVM y se prueba sin teléfono.
- **OpenGL ES en lugar de Filament.** Permite imitar vértices sin precisión y texturas afines de PS1 con shaders propios, y evita bibliotecas nativas.
- **Dibujo a pedido.** El visor solo dibuja cuando algo cambia.
- **Carga progresiva.** Mallas y texturas suben a la GPU de a 3 MB por cuadro, solo si son visibles, y se liberan si dejan de usarse.
- **Guardado seguro.** Archivo temporal, sincronización a disco, reemplazo y copia anterior. Si el principal está dañado, se abre la copia.

## Estado de las pruebas

Comprobado al desarrollar:

- 43 pruebas automáticas de formato, geometría, edición, colocación, imanes, recorrido del mapa, optimización, importación, conversión y exportación.
- Exportación a CONTRAATAQUE: cinco mapas distintos compilados con ps2dev dentro del juego y partidas simuladas de bots en su versión de PC. Falta probarlos en consola o emulador.
- Los glTF y GLB de los ejemplos pasan el validador oficial de Khronos sin errores.
- `mapa.h` de PS1 y PS2 compila con GCC para PC. **No se probó en una consola, un emulador ni con ps2sdk.**
- El lector TIM abre archivos reales de PSn00bSDK. El lector TMD se probó solo con un modelo generado para la prueba.
- Los shaders compilan y dibujan en un contexto WebGL2 (GLSL ES 3.00).

No comprobado: el funcionamiento en teléfonos concretos, el consumo de batería y el rendimiento real.

## Límites conocidos

- Los imanes trabajan con piezas en ángulo recto; las giradas en diagonal no se pegan.
- Mapas 2D de hasta 256×256 celdas. Texturas de hasta 1024 px al importar.
- Modelos importados de hasta 400 000 triángulos entre todos los archivos elegidos.
- glTF con compresión Draco o meshopt, esqueletos y animaciones no se importan.
- OBJ con polígonos cóncavos de más de 4 lados puede triangularse mal.
- TMD volcados de memoria con punteros absolutos no se pueden leer.
- El visor muestra hasta 4 luces puntuales a la vez y no dibuja sombras en vivo; «Fijar la luz en los vértices» sí las calcula.
- No se leen mapas de juegos comerciales: cada uno usa un formato propio.
