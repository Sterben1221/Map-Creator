# Exportación

**No existe un formato universal de mapa de PS1 o PS2.** Cada juego define el suyo. Salvo la exportación a CONTRAATAQUE, ningún archivo de acá es un mapa listo para un juego existente. Para usarlos, tu motor tiene que leer `mapa.h` o `nivel.json`, o hay que escribir un exportador específico (ver MOTOR_PROPIO.md).

| Exportador | Resultado |
|---|---|
| OBJ + MTL | ZIP con `escena.obj`, `escena.mtl` y texturas PNG o BMP |
| glTF | ZIP con `escena.gltf`, `escena.bin` y texturas |
| GLB | Un archivo |
| Escena JSON (MCSCENE) | ZIP con `escena.json` y texturas |
| Mapa 2D | ZIP con imagen, JSON, CSV por capa, colisiones y tiles |
| Paquete PS1 | ZIP con `mapa.h`, `mc_types.h`, `tim/`, `nivel.json`, `modelos/`, `texturas/`, `informe.txt` |
| Paquete PS2 | Igual, con `gs/*.rgba` en lugar de `tim/` |

OBJ no guarda colisiones ni datos de juego: van en `nivel.json` y, en los paquetes, también en `modelos/colisiones.obj`. BMP no guarda transparencia; esas zonas se escriben en magenta (255, 0, 255).

## MCSCENE, versión 1

JSON con `format: "mcscene"`. Coordenadas en metros, Y arriba, sistema diestro, caras antihorarias y V = 0 arriba.

- `environment`: ambiente, sol, cielo y niebla. Colores `#aarrggbb`.
- `textures`, `materials`: como en `.mcproj`, con ruta de archivo.
- `meshes`: `positions`, `normals`, `uvs`, `colors` y `parts[].slot` con `parts[].indices`. Las UV no incluyen la transformación del material.
- `objects`: malla, posición, rotación, escala, `matrix` por columnas, materiales por ranura, `lods`, `bounds`, `role`, `space` y capa.
- `collisions`: `shape` `BOX`, `CYLINDER` o `MESH`; `kind` `WALKABLE`, `BLOCKED`, `DAMAGE`, `WATER` o `TRIGGER`. `size` son medidas totales; en `MESH` es la escala.
- `markers`: `PLAYER_SPAWN`, `ENEMY_SPAWN`, `ITEM_SPAWN`, `CHECKPOINT`, `OBJECTIVE`, `DOOR`, `LADDER`, `INTERACT`, `COMBAT`, `SAFE`, `ROUTE`, `LIGHT`. `pos` es la base, salvo en `LIGHT`.
- `rooms`, `connections`, `groups`, `layers`, `map2d`.

## Paquete PS1

- `mapa.h` es C sin dependencias. Vértices `short`, 256 unidades por metro por defecto, relativos a la posición del objeto y ya rotados y escalados.
- Ejes de PS1: X derecha, Y hacia abajo, Z hacia adelante. Caras en sentido horario.
- Normales en punto fijo 4.12. Ángulos: 4096 = 360°.
- UV en píxeles relativos a la textura. Si una textura se repite, el motor necesita una ventana de textura (`DR_TWIN`), que exige medidas potencia de 2. Las caras con demasiadas repeticiones se dividen para que las UV entren en 8 bits.
- Color de vértice: 128 es brillo normal en caras texturizadas.
- Los TIM llevan su ubicación en VRAM a partir de x = 640 y sus paletas en las filas 480 a 511. `placed = 0` indica que no entró y quedó en (640, 0): hay que cargarlo por separado o achicar texturas.

## Paquete PS2

- `mapa.h` usa floats: posición de 4 componentes, normal, ST y color, en listas de triángulos por material, con estructuras alineadas a 16 bytes.
- `matrix` es 4×4 por columnas. Los niveles de detalle van en `lods`.
- `gs/*.rgba`: sin cabecera, 4 bytes por píxel R, G, B, A con alfa de 0 a 128. Es la disposición PSMCT32 que usa el GS y que admite gsKit con `GS_PSM_CT32`.
- `mc_collision_tris` trae los triángulos de las colisiones de geometría.
- Los archivos no incluyen código de dibujo ni paquetes DMA/VIF: eso depende del motor.

`informe.txt` resume límites superados, texturas ajustadas y avisos. Los límites de textura (256×256 en PS1, 1024×1024 en PS2) y de memoria de video (1 MB y 4 MB) son del hardware. El presupuesto de triángulos es una guía que se cambia en Escena.

## Optimizar antes de exportar

En la ventana Exportar se elige un nivel. La app optimiza una copia: el proyecto, las colisiones y los choques no cambian. La exportación Mapa 2D no se optimiza.

| Nivel | Qué hace |
|---|---|
| Sin pérdida | Quita caras que no se pueden ver (dentro de otra pieza, contra el suelo o debajo del mapa), une caras del mismo plano y junta texturas y materiales repetidos. |
| Media | Además simplifica curvas y relieve con un desvío de hasta 2 cm, y reduce texturas a 128 px (64 en PS1). |
| Fuerte | Desvío de hasta 6 cm y texturas a 64 px (32 en PS1). |

- Una cara se quita solo si está entera dentro de una caja opaca o apoyada en el suelo. Las puertas no tapan nada, porque se abren.
- Si tu motor mueve o rompe objetos, usá «No»: al moverlos se verían los huecos de las caras quitadas.
- En PS1 no se crean aristas de más de 4 m (8 m en PS2), para no deformar más las texturas.
- En CONTRAATAQUE cada baldosa de textura cubre desde 2 m, 2,6 m o 3,6 m según el nivel. Cuanto más grande, menos triángulos y más borrosa y deformada de cerca.

## CONTRAATAQUE

Genera `map.c` y `map.h` para reemplazar los del repositorio `contraataque`. Conservan todas las funciones que usa `game.c`, así que no hay que tocar el resto del juego.

1. Colocá una «Aparición del jugador» (equipo GIGN) y una «Aparición de enemigo» (equipo GUERRILLA). Podés cambiar el equipo escribiendo GIGN o GUERRILLA en la etiqueta.
2. Exportar, CONTRAATAQUE. Se guarda un ZIP con los dos archivos y un LEEME.
3. Guardá una copia de los originales y subí los nuevos a la raíz del repositorio del juego.

- **Tamaño:** hasta 88×88 m y 3000 volúmenes sólidos.
- **Texturas:** hasta 15, a 64×64. Las que menos superficie cubren pasan a color liso.
- **Triángulos:** el dibujo se divide para que las texturas no se deformen tanto. Con más de 5000 avisa que puede ir lento.
- **Pasillos y puertas:** al menos 1 m de ancho. Las puertas salen abiertas.
- **Altura:** todos aparecen en el suelo principal o sobre un terreno. Los bots no saltan, pero suben escalones de hasta 42 cm y rampas.
- **Modelos importados de una pieza:** los choques se aproximan con cajas de 25 cm, y un suelo casi pegado debajo de otro puede asomar. Se evita borrando el suelo de abajo antes de importar.
- **No se exportan** objetos para recoger, zonas de daño, luces ni puntos de control: el juego no los usa.
- `map.h` define `map_draw_radar` como macro que ajusta la variable `rs` de `game.c`. Si cambiás esa parte del juego, pasale siempre una variable `float`.
